"""Uruchom: python catalog/test_build.py"""
import gzip
import sqlite3
import tempfile
from pathlib import Path

import off
from build import build

XML = """<?xml version="1.0" encoding="UTF-8"?>
<produktyLecznicze stanNaDzien="2026-10-22" xmlns="http://rejestry.ezdrowie.gov.pl/rpl/eksport-danych-v6.0.0">
  <produktLeczniczy nazwaProduktu="Apap" rodzajPreparatu="ludzki" nazwaPowszechnieStosowana="Paracetamolum"
      nazwaPoprzedniaProduktu="brak" moc="500 mg" nazwaPostaciFarmaceutycznej="Tabletki" podmiotOdpowiedzialny="US Pharmacia"
      typProcedury="NAR" ulotka="https://x/649/leaflet" charakterystyka="" id="100006494">
    <kodyATC><kodATC>N02BE01</kodATC></kodyATC>
    <substancjeCzynne>
      <substancjaCzynna nazwaSubstancji="Paracetamolum" iloscSubstancji="500" jednostkaMiaryIlosciSubstancji="mg"
          iloscPreparatu="" jednostkaMiaryIlosciPreparatu="" innyOpisIlosci=""/>
    </substancjeCzynne>
    <opakowania>
      <opakowanie kodGTIN="5909990296026" kategoriaDostepnosci="OTC" skasowane="NIE" numerEu="" id="962">
        <jednostkiOpakowania>
          <jednostkaOpakowania liczbaOpakowan="" rodzajOpakowania="" pojemnosc="60" jednostkaPojemnosci="tabl." informacjeDodatkowe=""/>
        </jednostkiOpakowania>
        <zgodyPrezesa><zgodaPrezesa><nrZgodyPrezesa>UR/Z/1</nrZgodyPrezesa>
          <GTINZagraniczne><GTINZagraniczny numer="05050459002044"/></GTINZagraniczne></zgodaPrezesa></zgodyPrezesa>
      </opakowanie>
      <opakowanie kodGTIN="05909990296033" kategoriaDostepnosci="OTC" skasowane="TAK" numerEu="" id="963">
        <jednostkiOpakowania>
          <jednostkaOpakowania liczbaOpakowan="4" rodzajOpakowania="fiol." pojemnosc="0,5" jednostkaPojemnosci="ml" informacjeDodatkowe=""/>
        </jednostkiOpakowania>
      </opakowanie>
      <opakowanie kodGTIN="" kategoriaDostepnosci="OTC" skasowane="NIE" numerEu="" id="964"><jednostkiOpakowania/></opakowanie>
    </opakowania>
  </produktLeczniczy>
  <produktLeczniczy nazwaProduktu="Vet" rodzajPreparatu="weterynaryjny" typProcedury="NAR" id="100000014">
    <opakowania><opakowanie kodGTIN="05909990000001" skasowane="NIE" id="1"/></opakowania>
  </produktLeczniczy>
</produktyLecznicze>"""

with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as d:  # Windows trzyma blokadę pliku SQLite
    xml, db_path = Path(d, 'in.xml'), Path(d, 'out.sqlite')
    xml.write_text(XML, encoding='utf-8')
    assert build(xml, db_path) == (1, '2026-10-22')
    db = sqlite3.connect(db_path)
    q = lambda sql, *a: db.execute(sql, a).fetchall()

    scan = 'SELECT p.nazwa, o.zawartosc, k.zrodlo FROM kod k JOIN opakowanie o ON o.id = k.opakowanie_id JOIN produkt p ON p.id = o.produkt_id WHERE k.gtin = ?'
    assert q(scan, '05909990296026') == [('Apap', '60 tabl.', 'rpl')], '13-cyfrowy GTIN ma być znormalizowany do 14'
    assert q(scan, '05050459002044') == [('Apap', '60 tabl.', 'zgoda_prezesa')]
    assert q(scan, '05909990296033') == [('Apap', '4 fiol. 0,5 ml', 'rpl')], 'wykreślone opakowania zostają'
    assert q(scan, '05909990000001') == [], 'bez weterynaryjnych'
    assert q('SELECT id, nazwa_powszechna, chpl_url FROM produkt') == [(649, 'Paracetamolum', None)]
    assert q('SELECT ilosc, jednostka, skasowane FROM opakowanie ORDER BY id') == [(60.0, 'tabl.', 0), (4.0, 'fiol.', 1)]
    assert q('SELECT ilosc FROM substancja') == [('500 mg',)]
    assert q('SELECT kod FROM atc') == [('N02BE01',)]
    assert q('PRAGMA user_version') == [(1,)]
    assert q("SELECT key FROM meta WHERE key LIKE '%off%'") == [], 'bez OFF meta jak dotychczas'
    assert q('SELECT count(*) FROM produkt WHERE id < 0') == [(0,)]
    db.close()

# --- off.py: filtry na miniaturowym zrzucie gz-CSV (kolejność kolumn inna niż w prawdziwym zrzucie) ---
HEADER = ['code', 'url', 'product_name', 'generic_name', 'quantity', 'brands', 'categories_tags']
DUMP = [
    ['4006381333931', 'u', 'Vitamin C 60 capsules', '', '60 capsules', 'Acme,Other', 'en:food,en:dietary-supplements'],
    ['5909990296026', 'u', 'Apap Suplement', '', '', 'X', 'en:dietary-supplements'],  # GTIN leku z RPL
    ['96385074', 'u', 'Magnez', '', '30 tabs', 'Mg', 'en:dietary-supplements,en:vitamins'],  # EAN-8 -> GTIN-14
    ['4006381333932', 'u', 'Zły kod kontrolny', '', '', '', 'en:dietary-supplements'],
    ['abc12345', 'u', 'Nienumeryczny', '', '', '', 'en:dietary-supplements'],
    ['1234567', 'u', 'Za krótki', '', '', '', 'en:dietary-supplements'],
    ['123456789012345', 'u', 'Za długi', '', '', '', 'en:dietary-supplements'],
    ['0000000000000', 'u', 'Same zera', '', '', '', 'en:dietary-supplements'],
    ['5901234123457', 'u', '', 'Generic z opisu', 'Gummies 90 g', '', 'en:dietary-supplements'],
    ['4902430747059', 'u', '', '', '', 'Tylko Marka', 'en:dietary-supplements'],
    ['4015000000000', 'u', '', '', '', '', 'en:dietary-supplements'],  # brak nazwy
    ['8712345678906', 'u', 'Inny tag', '', '', '', 'en:dietary-supplements-x,en:food'],  # prefiltr tak, filtr ścisły nie
    ['4000000000009', 'u', 'Chleb', '', '', '', 'en:breads'],
    ['4006381333931', 'u', 'Duplikat', '', '', '', 'en:dietary-supplements'],
    ['4012345678901', 'u', 'Białko serwatkowe', '', '500 g', '', 'en:dietary-supplements'],
]
dump_gz = gzip.compress(''.join('\t'.join(r) + '\n' for r in [HEADER] + DUMP).encode('utf-8'))

with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as d:
    src, tsv = Path(d, 'off.csv.gz'), Path(d, 'off-supplements.tsv')
    src.write_bytes(dump_gz)
    rows, stats = off.extract(src)
    assert [r[0] for r in rows] == ['04006381333931', '05909990296026', '00000096385074', '05901234123457',
                                    '04902430747059', '04012345678901'], rows
    assert stats == {'tag': 1, 'kod': 5, 'nazwa': 1, 'duplikat': 1}, stats
    by = {r[0]: r for r in rows}
    assert by['04006381333931'] == ('04006381333931', 'Vitamin C 60 capsules', 'Acme', '60 capsules', 'Kapsułki', '60', 'kaps.')
    assert by['00000096385074'][4:] == ('Tabletki', '30', 'tabl.')
    assert by['05901234123457'][1:] == ('Generic z opisu', '', 'Gummies 90 g', 'Żelki', '', ''), 'nazwa z generic_name'
    assert by['04902430747059'][1:3] == ('Tylko Marka', 'Tylko Marka'), 'nazwa z marki'
    assert by['04012345678901'][4:] == ('', '', ''), 'brak postaci bez słowa kluczowego'
    assert off.form_of('Whey powder', '') == 'Proszek' and off.form_of('Vit D', '10 ml') == 'Płyn'
    assert off.form_of('Omega krople', '') == 'Krople' and off.form_of('Herbata html', '') == ''
    assert off.count_of('100 softgels') == ('100', 'kaps.') and off.count_of('2 kg') == ('', '')

    tsv.write_text('stary', encoding='utf-8')
    try:
        off.main(src, tsv)  # tylko 6 suplementów < MIN_SUPPLEMENTS
        raise AssertionError('powinno zakończyć się błędem')
    except SystemExit:
        pass
    assert tsv.read_text(encoding='utf-8') == 'stary', 'poprzedni plik nietknięty'
    assert not Path(f'{tsv}.tmp').exists()
    off.main(src, tsv, minimum=1)
    assert len(tsv.read_text(encoding='utf-8').splitlines()) == 6

    # --- build z OFF ---
    xml, db_path, db_bad = Path(d, 'in.xml'), Path(d, 'out.sqlite'), Path(d, 'bad.sqlite')
    xml.write_text(XML, encoding='utf-8')
    assert build(xml, db_path, tsv) == (1, '2026-10-22'), 'produkty RPL liczone bez suplementów'
    db = sqlite3.connect(db_path)
    q = lambda sql, *a: db.execute(sql, a).fetchall()
    assert q(scan, '04006381333931') == [('Vitamin C 60 capsules', '60 capsules', 'off')]
    assert q(scan, '00000096385074') == [('Magnez', '30 tabs', 'off')]
    assert q(scan, '05909990296026') == [('Apap', '60 tabl.', 'rpl')], 'GTIN z RPL nie jest dublowany'
    assert q('SELECT count(*) FROM kod WHERE zrodlo = ?', 'off') == [(5,)]
    assert q('SELECT count(*) FROM produkt WHERE id < 0') == [(5,)]
    assert q('SELECT count(*) FROM opakowanie WHERE id < 0 AND id = produkt_id') == [(5,)]
    assert q('SELECT id, nazwa, moc, postac, podmiot, procedura FROM produkt WHERE id = ?', -4006381333931) == [
        (-4006381333931, 'Vitamin C 60 capsules', None, 'Kapsułki', 'Acme', 'OFF')]
    assert q('SELECT zawartosc, ilosc, jednostka, skasowane FROM opakowanie WHERE id = ?', -4006381333931) == [
        ('60 capsules', 60.0, 'kaps.', 0)]
    assert q('SELECT zawartosc, ilosc FROM opakowanie WHERE id = ?', -4902430747059) == [('', None)]
    meta = dict(q('SELECT key, value FROM meta'))
    assert meta['zrodlo'].startswith('Rejestr Produktów Leczniczych') and 'ODbL 1.0' in meta['zrodlo'], meta
    assert meta['produkty_off'] == '5' and len(meta['off_stan']) == 10, meta
    assert q('SELECT count(*) FROM produkt WHERE id > 0') == [(1,)]
    db.close()

    # brak lub uszkodzony plik OFF: sam RPL, bez wyjątku
    Path(d, 'bad.tsv').write_text('to nie jest tsv\n', encoding='utf-8')
    for bad in (Path(d, 'nie-ma.tsv'), Path(d, 'bad.tsv')):
        db_bad.unlink(missing_ok=True)
        assert build(xml, db_bad, bad) == (1, '2026-10-22')
        db = sqlite3.connect(db_bad)
        assert db.execute('SELECT count(*) FROM produkt WHERE id < 0').fetchall() == [(0,)]
        assert db.execute("SELECT count(*) FROM meta WHERE key LIKE '%off%'").fetchall() == [(0,)]
        db.close()
print('ok')
