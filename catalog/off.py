"""Wyciąga suplementy diety z nocnego zrzutu Open Food Facts (en.openfoodfacts.org.products.csv.gz).

Użycie: python off.py en.openfoodfacts.org.products.csv.gz off-supplements.tsv
Wynik:  TSV z kolumnami code, name, brand, quantity, postac, ilosc, jednostka (kod to GTIN-14).
Zrzut to TSV bez cudzysłowów, jeden produkt na linię, ~200 kolumn. Dane niezaufane: nic z nich nie wykonujemy.
Dalszy ciąg (doklejenie do katalogu): build.py, opis w docs/catalog.md.
"""
import gzip
import os
import re
import sys

MIN_SUPPLEMENTS = 5000  # ponytail: ochrona przed uciętym zrzutem, nie nadpisujemy wtedy poprzedniego pliku
TAG = 'en:dietary-supplements'

# kolejność ma znaczenie: pierwsza pasująca postać wygrywa
FORMS = [
    ('Kapsułki', re.compile(r'capsul|softgel|kaps|\bcaps?\b')),
    ('Tabletki', re.compile(r'tablet|\btabs?\b|tabl')),
    ('Żelki', re.compile(r'gumm(?:y|ies)|\bżel(?:ki)?\b')),
    ('Proszek', re.compile(r'powder|poudre|prosz')),
    ('Krople', re.compile(r'drops|krople')),
    ('Płyn', re.compile(r'\bml\b|liquid')),
]
COUNT = re.compile(r'(\d+)\s*(capsules|capsule|caps|softgels|softgel|tablets|tablet|tabs|tab|gummies|kaps|tabl)',
                   re.I)
UNITS = {'cap': 'kaps.', 'soft': 'kaps.', 'kaps': 'kaps.', 'tab': 'tabl.', 'gumm': 'żelki'}


def gtin14(code):
    """GTIN-14 albo None: 8-14 cyfr, poprawna cyfra kontrolna GS1, nie same zera."""
    if not (code.isascii() and code.isdigit() and 8 <= len(code) <= 14):
        return None
    g = code.zfill(14)
    if not g.strip('0'):
        return None
    total = sum(int(d) * (3 if i % 2 == 0 else 1) for i, d in enumerate(reversed(g[:-1])))
    return g if (10 - total % 10) % 10 == int(g[-1]) else None


def form_of(name, quantity):
    text = f'{name} {quantity}'.lower()
    return next((form for form, rx in FORMS if rx.search(text)), '')


def count_of(quantity):
    m = COUNT.search(quantity)
    if not m:
        return '', ''
    word = m.group(2).lower()
    return m.group(1), next(u for k, u in UNITS.items() if word.startswith(k))


def extract(gz_path):
    """Zwraca (wiersze, statystyki odrzuceń). Strumieniowo, linia po linii."""
    rows, seen = [], set()
    stats = {'tag': 0, 'kod': 0, 'nazwa': 0, 'duplikat': 0}
    with gzip.open(gz_path, 'rt', encoding='utf-8', errors='replace', newline='\n') as f:
        header = f.readline().rstrip('\r\n').split('\t')
        try:
            ix = [header.index(c) for c in
                  ('code', 'product_name', 'generic_name', 'quantity', 'brands', 'categories_tags')]
        except ValueError as e:
            sys.exit(f'Zrzut OFF bez oczekiwanej kolumny: {e}')
        for line in f:
            if TAG not in line:  # szybki prefiltr, parsujemy tylko trafienia
                continue
            fields = line.rstrip('\r\n').split('\t')
            if len(fields) <= max(ix):
                continue
            code, product, generic, quantity, brands, tags = (fields[i].strip() for i in ix)
            if TAG not in tags.split(','):
                stats['tag'] += 1
                continue
            g = gtin14(code)
            if not g:
                stats['kod'] += 1
                continue
            brand = brands.split(',')[0].strip()
            # ponytail: marka to nie nazwa; bez nazwy kod zostaje dla zapytania na żywo (czyta product_name_pl)
            name = product or generic
            if not name:
                stats['nazwa'] += 1
                continue
            if g in seen:
                stats['duplikat'] += 1
                continue
            seen.add(g)
            count, unit = count_of(quantity)
            rows.append((g, name, brand, quantity, form_of(name, quantity), count, unit))
    return rows, stats


def main(gz_path, out_path, minimum=MIN_SUPPLEMENTS):
    rows, stats = extract(gz_path)
    print(f'{len(rows)} suplementów, odrzucone: {stats}')
    if len(rows) < minimum:
        sys.exit(f'Za mało suplementów ({len(rows)} < {minimum}), nie nadpisuję {out_path}.')
    tmp = f'{out_path}.tmp'
    with open(tmp, 'w', encoding='utf-8', newline='\n') as f:
        for r in rows:
            f.write('\t'.join(c.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ') for c in r) + '\n')
    os.replace(tmp, out_path)


if __name__ == '__main__':
    main(*sys.argv[1:3])
