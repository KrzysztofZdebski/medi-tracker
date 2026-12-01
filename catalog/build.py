"""Buduje katalog leków (SQLite) z eksportu XML Rejestru Produktów Leczniczych.

Użycie: python build.py overall.xml out_dir/ [off-supplements.tsv]
Wynik:  out_dir/leki.sqlite.gz, out_dir/version.json
Opcjonalny TSV z suplementami (off.py, Open Food Facts) jest doklejany z ujemnymi ID i zrodlo='off'.
Opis pól źródłowych: docs/rpl.md, schemat wyniku: docs/catalog.md.
"""
import gzip
import hashlib
import json
import sqlite3
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

SCHEMA_VERSION = 1  # zmieniać przy zmianie schematu, której nie zniosą wydane aplikacje (version.json: schema)
MIN_PRODUCTS = 15000  # ponytail: ochrona przed opublikowaniem uciętego eksportu, dziś jest ~19 tys.
OFF_ZRODLO = 'suplementy: Open Food Facts (openfoodfacts.org), licencja ODbL 1.0 (zawartość: DbCL)'
NS = '{http://rejestry.ezdrowie.gov.pl/rpl/eksport-danych-v6.0.0}'

# Tylko to, co czyta aplikacja (CatalogRepository.findByEan), plus atrybucja licencyjna w meta.
SCHEMA = """
CREATE TABLE meta (key TEXT NOT NULL PRIMARY KEY, value TEXT NOT NULL);
CREATE TABLE produkt (
    id INTEGER NOT NULL PRIMARY KEY,      -- wewnętrzne ID RPL, to samo co w URL-ach ulotek; suplementy z OFF mają ujemne
    nazwa TEXT NOT NULL,
    moc TEXT,
    postac TEXT,
    podmiot TEXT
);
CREATE TABLE opakowanie (
    id INTEGER NOT NULL PRIMARY KEY,      -- wewnętrzne ID opakowania w RPL
    produkt_id INTEGER NOT NULL,
    zawartosc TEXT NOT NULL,              -- np. "4 fiol. 5 ml", "60 tabl."
    ilosc REAL,                           -- ile sztuk w środku: 60 (tabl.), 4 (fiol.); NULL dla zestawów
    skasowane INTEGER NOT NULL            -- 1 = wykreślone z rejestru, zostawiamy dla starych pudełek
);
CREATE TABLE kod (
    gtin TEXT NOT NULL,                   -- zawsze 14 cyfr
    opakowanie_id INTEGER NOT NULL,
    zrodlo TEXT NOT NULL,                 -- 'rpl', 'zgoda_prezesa' (obcy kod z importu) albo 'off' (suplement)
    PRIMARY KEY (gtin, opakowanie_id)
);
"""


def blank(v):
    v = (v or '').strip()
    return None if v in ('', '-', 'brak') else v


def num(v):
    try:
        return float(v.replace(',', '.'))
    except (AttributeError, ValueError):
        return None


def pack_contents(units):
    parts = [' '.join(filter(None, (blank(u.get(k)) for k in
                                    ('liczbaOpakowan', 'rodzajOpakowania', 'pojemnosc', 'jednostkaPojemnosci'))))
             for u in units]
    return ' + '.join(p for p in parts if p)


def load_off(off_path):
    """Wiersze z off-supplements.tsv (kolumny jak w off.py) albo wyjątek, gdy plik jest uszkodzony."""
    rows = []
    with open(off_path, encoding='utf-8', newline='\n') as f:
        for line in f:
            r = line.rstrip('\n').split('\t')
            if len(r) != 7 or len(r[0]) != 14 or not r[0].isascii() or not r[0].isdigit() or not r[1]:
                raise ValueError(f'zła linia w {off_path}: {line[:80]!r}')
            rows.append(r)
    return rows


def add_off(db, off_path):
    """Dokleja suplementy. Błąd pliku = ostrzeżenie i sam RPL, nigdy wyjątek."""
    try:
        rows = load_off(off_path)
    except (OSError, ValueError) as e:
        print(f'OSTRZEŻENIE: pomijam suplementy OFF ({e})', file=sys.stderr)
        return
    count = 0
    for gtin, name, brand, quantity, form, qty, _unit in rows:
        if db.execute('SELECT 1 FROM kod WHERE gtin = ?', (gtin,)).fetchone():
            continue  # lek z RPL ma pierwszeństwo; pomija też powtórzony GTIN w samym pliku
        oid = -int(gtin)
        db.execute('INSERT INTO produkt VALUES (?,?,?,?,?)', (oid, name, None, form or None, brand or None))
        db.execute('INSERT INTO opakowanie VALUES (?,?,?,?,?)', (oid, oid, quantity, num(qty), 0))
        db.execute('INSERT INTO kod VALUES (?,?,?)', (gtin, oid, 'off'))
        count += 1
    db.execute('UPDATE meta SET value = value || ? WHERE key = ?', ('; ' + OFF_ZRODLO, 'zrodlo'))
    print(f'{count} suplementów z OFF')


def build(xml_path, db_path, off_path=None):
    root = ET.parse(xml_path).getroot()
    db = sqlite3.connect(db_path)
    db.executescript(SCHEMA)
    products = 0
    for p in root.iter(NS + 'produktLeczniczy'):
        if p.get('rodzajPreparatu') != 'ludzki':
            continue
        packs = [o for o in p.iter(NS + 'opakowanie') if blank(o.get('kodGTIN'))]
        if not packs:  # bez GTIN nie da się zeskanować, np. warianty CEN niesprzedawane w PL
            continue
        pid = int(p.get('id')[1:-1])  # "1" + ID + cyfra kontrolna, patrz docs/rpl.md
        products += 1
        db.execute('INSERT INTO produkt VALUES (?,?,?,?,?)', (
            pid, p.get('nazwaProduktu'), blank(p.get('moc')), blank(p.get('nazwaPostaciFarmaceutycznej')),
            blank(p.get('podmiotOdpowiedzialny'))))
        for o in packs:
            oid = int(o.get('id'))
            units = list(o.iter(NS + 'jednostkaOpakowania'))
            count = None
            if len(units) == 1:  # "60 tabl." -> 60, "4 fiol. 5 ml" -> 4; zestawy pomijamy
                count = num(blank(units[0].get('liczbaOpakowan')) or units[0].get('pojemnosc'))
            db.execute('INSERT INTO opakowanie VALUES (?,?,?,?,?)', (
                oid, pid, pack_contents(units), count, int(o.get('skasowane') == 'TAK')))
            codes = [(o.get('kodGTIN').strip().zfill(14), 'rpl')]
            codes += [(g.get('numer').strip().zfill(14), 'zgoda_prezesa') for g in o.iter(NS + 'GTINZagraniczny')]
            db.executemany('INSERT OR IGNORE INTO kod VALUES (?,?,?)', [(g, oid, z) for g, z in codes])
    stan = root.get('stanNaDzien')
    db.executemany('INSERT INTO meta VALUES (?,?)', [
        ('stan_na_dzien', stan),
        ('zrodlo', 'Rejestr Produktów Leczniczych, URPL / Centrum e-Zdrowia, licencja CC BY 4.0')])
    if off_path:
        add_off(db, off_path)
    db.commit()
    db.execute('VACUUM')
    db.close()
    return products, stan


def main(xml_path, out_dir, off_path=None):
    out = Path(out_dir)
    out.mkdir(parents=True, exist_ok=True)
    db_path = out / 'leki.sqlite'
    db_path.unlink(missing_ok=True)
    products, stan = build(xml_path, db_path, off_path)
    if products < MIN_PRODUCTS:
        sys.exit(f'Za mało produktów ({products} < {MIN_PRODUCTS}), nie publikuję.')
    raw = db_path.read_bytes()
    (out / 'leki.sqlite.gz').write_bytes(gzip.compress(raw, 9, mtime=0))
    (out / 'version.json').write_text(json.dumps({
        'schema': SCHEMA_VERSION,
        'stan_na_dzien': stan,
        'sha256': hashlib.sha256(raw).hexdigest(),  # suma pliku PO rozpakowaniu
        'size': len(raw),
    }, indent=2))
    print(f'{products} produktów, stan na {stan}, {len(raw) / 1e6:.1f} MB')


if __name__ == '__main__':
    main(*sys.argv[1:4])
