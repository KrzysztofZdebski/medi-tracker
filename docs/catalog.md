# Katalog leków (SQLite)

Plik SQLite z lekami ludzkimi z RPL, które da się zeskanować, czyli mają GTIN, oraz (od momentu wdrożenia importu) z suplementami diety z Open Food Facts (OFF), tak że to samo zapytanie po GTIN zwraca jedno i drugie. Kontener `catalog` na serwerze kryzys-server buduje go codziennie, a serwer mediTracker go wystawia. Aplikacja pobiera cały plik i wyszukuje lokalnie (offline, bez wysyłania na serwer informacji o lekach użytkownika).

## Adresy

| Plik | URL |
|---|---|
| Wersja | https://kryzys-server.tail9dde62.ts.net:10000/catalog/version.json |
| Baza (gzip) | https://kryzys-server.tail9dde62.ts.net:10000/catalog/leki.sqlite.gz |

`version.json`:
```json
{ "schema": 1, "stan_na_dzien": "2026-10-16", "sha256": "…", "size": 13475840, "produkty_off": 24000, "off_stan": "2026-11-27" }
```
- `sha256` i `size` dotyczą pliku **po rozpakowaniu**.
- `schema` to wersja schematu; zapisana jest też w bazie jako `PRAGMA user_version`. Dodanie suplementów nie zmieniło schematu (te same tabele i kolumny), więc zostaje `1`.
- `produkty_off` to liczba suplementów z OFF w pliku (0, gdy build poszedł bez OFF).
- `off_stan` to data (UTC) pliku cache z suplementami, z którego zbudowano katalog, albo `brak`. To data wyciągu z OFF, nie data buildu, więc bywa starsza o do kilku dni. Stare aplikacje nieznane pola ignorują.

Rozmiar (stan na 2026-10-16): 13,5 MB, a po gzipie 3,8 MB. Zawiera 19 062 produkty, 67 917 opakowań i 68 393 kody (w tym 476 zagranicznych ze zgód Prezesa URPL).

## Jak aplikacja ma aktualizować

1. Pierwszą wersję bazy dołączyć do APK (Room `createFromAsset`), żeby skanowanie działało od razu po instalacji.
2. Raz dziennie (WorkManager, najlepiej tylko przez Wi-Fi) pobrać `version.json`.
3. Jeśli `stan_na_dzien` jest nowszy niż lokalny, a `schema` taki sam jak obsługiwany przez aplikację:
   - pobrać `.gz` do pliku tymczasowego i rozpakować (`GZIPInputStream`);
   - sprawdzić `sha256`;
   - dopiero wtedy podmienić plik.
4. Jeśli `schema` jest wyższy niż obsługiwany, nic nie robić: stara aplikacja zostaje na starym katalogu.

**Katalog trzymać w osobnej bazie niż dane użytkownika**, żeby podmiana pliku nie mogła dotknąć historii przyjęć. Z danych użytkownika odwołujemy się do katalogu przez `opakowanie.id` / `produkt.id` (stabilne ID z RPL).

## Schemat

Pełna definicja jest w [`catalog/build.py`](../catalog/build.py) (`SCHEMA`). Znaczenie pól źródłowych opisuje [rpl.md](rpl.md).

| Tabela | Klucz | Zawartość |
|---|---|---|
| `meta` | `key` | `stan_na_dzien`, `zrodlo` (do wyświetlenia w aplikacji, wymóg licencji CC BY i ODbL), a gdy są suplementy: `off_stan`, `produkty_off` |
| `produkt` | `id` = wewnętrzne ID RPL (suplementy OFF: ujemne) | nazwa, nazwa powszechna, moc, postać, podmiot, procedura, linki do ulotki i ChPL |
| `atc` | (`produkt_id`, `kod`) | kody ATC |
| `substancja` | — | substancje czynne z ilością jako tekst („4 mg/5 ml”) |
| `opakowanie` | `id` = ID opakowania w RPL | zawartość jako tekst, `ilosc` + `jednostka` (ile sztuk w środku; wypełnione w 98%, NULL dla zestawów), kategoria dostępności, `skasowane`, `numer_eu` |
| `kod` | (`gtin`, `opakowanie_id`) | GTIN-14 → opakowanie; `zrodlo` = `rpl`, `zgoda_prezesa` albo `off` |

Skan pudełka:
```sql
SELECT p.*, o.*
FROM kod k
JOIN opakowanie o ON o.id = k.opakowanie_id
JOIN produkt p ON p.id = o.produkt_id
WHERE k.gtin = :gtin14;   -- GTIN z kodu uzupełnić zerami do 14 cyfr
```
Jeden GTIN może zwrócić **więcej niż jeden wiersz** (kilka duplikatów w RPL), więc aplikacja musi to obsłużyć.

Co jest odfiltrowane, a co zostawione:
- odfiltrowane: leki weterynaryjne i opakowania bez GTIN;
- zostawione: opakowania wykreślone (`skasowane = 1`), bo użytkownik może mieć stare pudełko.

**Room:** przy `createFromAsset` / `createFromFile` Room porównuje schemat pliku z encjami. Typy (`INTEGER`/`TEXT`/`REAL`) i `NOT NULL` w encjach muszą dokładnie odpowiadać `SCHEMA`.

### Suplementy z Open Food Facts (`zrodlo = 'off'`)

Suplementy to produkty z OFF z kategorią dokładnie `en:dietary-supplements`, wybrane przez [`catalog/off.py`](../catalog/off.py) z nocnego zrzutu `en.openfoodfacts.org.products.csv.gz` (~1,5 GB). `build.py` dokleja je do tych samych tabel:

| Tabela | Wartości dla suplementu |
|---|---|
| `produkt` | `id = -GTIN14` (**ujemne**, nie koliduje z dodatnimi ID z RPL), `nazwa` (z `product_name`, w razie braku `generic_name`, potem marka), `podmiot` = marka (pierwsza z `brands`), `postac` zgadnięta z nazwy i ilości (`Kapsułki`, `Tabletki`, `Żelki`, `Proszek`, `Krople`, `Płyn`, albo NULL), `procedura = 'OFF'`, reszta (`moc`, `nazwa_powszechna`, linki) NULL |
| `opakowanie` | `id = produkt_id = -GTIN14`, `zawartosc` = pole `quantity` z OFF (albo `''`), `ilosc`/`jednostka` tylko gdy `quantity` mówi „60 capsules”, „30 tabs” itp. (`kaps.`, `tabl.`, `żelki`), `skasowane = 0`, `kategoria` NULL |
| `kod` | (`gtin14`, `-GTIN14`, `'off'`) |

- Brak `atc` i `substancja` dla suplementów.
- Aplikacja nie może zakładać, że `produkt.id` i `opakowanie.id` są dodatnie. ID są stabilne, bo wynikają z GTIN.
- GTIN już obecny w `kod` z RPL jest pomijany: lek ma pierwszeństwo.
- Z OFF odrzucane są kody nienumeryczne lub o długości spoza 8–14 cyfr, z błędną cyfrą kontrolną GS1, same zera, oraz produkty bez żadnej nazwy. Kody są dopełniane zerami do 14 cyfr.
- Nazwy i marki to dane wpisywane przez społeczność OFF: bywają błędne lub w obcym języku. Są **niezweryfikowane**, a w UI warto je odróżnić od leków (np. po `procedura = 'OFF'`).

**Licencja.** Dane OFF są na licencji ODbL 1.0, a ich zawartość na DbCL. Plik katalogu zawiera te dane, więc w tej części podlega ODbL (udostępnianie na tych samych warunkach i wymóg atrybucji). `meta.zrodlo` zawiera obie atrybucje i aplikacja ma ją wyświetlać (np. w „O aplikacji”):
```
Rejestr Produktów Leczniczych, URPL / Centrum e-Zdrowia, licencja CC BY 4.0; suplementy: Open Food Facts (openfoodfacts.org), licencja ODbL 1.0 (zawartość: DbCL)
```

### Suplementy w aplikacji

- **Rodzaj produktu.** Trafienie z `kod.zrodlo = 'off'` to suplement (`MedicationKind.Supplement`), każde inne to lek. Rodzaj wybiera też użytkownik w formularzu danych („Lek” / „Suplement”) i zapisuje przy produkcie (`kind` w `medication`, `med_kind` w historii; Room wersja 2, `MIGRATION_1_2`, stare wiersze to leki). Suplement nie ma obowiązkowej mocy (w bazie zostaje pusty ciąg), a z `opakowanie.zawartosc` w rodzaju „120 g” aplikacja nie zgaduje zapasu: bierze `opakowanie.ilosc` albo domyślne 30.
- **Pierwszeństwo przy powtórzonym GTIN.** Zapytanie bierze jeden wiersz i preferuje opakowanie niewykreślone (`ORDER BY o.skasowane LIMIT 1`).
- **Aktualizacja katalogu.** Telefon pobiera plik, gdy zmieni się `sha256` z `version.json`, a nie tylko `stan_na_dzien` (katalog z suplementami ma tę samą datę RPL co poprzedni).
- **Zapytanie na żywo.** Gdy kodu nie ma w lokalnym katalogu, aplikacja pyta Open Food Facts: `GET https://world.openfoodfacts.org/api/v2/product/{ean}?fields=product_name,brands,quantity`, z nagłówkiem `User-Agent: mediTracker/<wersja> (Android)` i limitem 8 s na całe wywołanie. Wychodzi tylko zeskanowany kod, ale serwis widzi adres IP urządzenia (informuje o tym „O aplikacji”). Wynik (`status = 1` i niepusta nazwa) to suplement z oznaczeniem „Dane z Open Food Facts (baza społecznościowa)”; każdy inny wynik lub błąd to „Nie znaleziono produktu”. Wynik nie jest nigdzie zapamiętywany. Implementacja: `data/catalog/OpenFoodFactsClient.kt`.

## Pipeline

Katalog buduje kontener `catalog` na kryzys-server (`docker compose`, szczegóły w [`server/README.md`](../server/README.md)). Uruchamia się codziennie około 05:17 UTC, a przy starcie kontenera tylko gdy brak `version.json` albo ustawiono zmienną `BUILD_ON_START` (dowolna niepusta wartość; wymusza build przy **każdym** starcie, więc ustawiać na czas wdrożenia, np. `BUILD_ON_START=1 docker compose -p meditracker up -d --build catalog`). Kolejne kroki:
1. Test `catalog/test_build.py`.
2. Odświeżenie cache suplementów (best effort, patrz niżej).
3. Pobranie `overall.xml`.
4. `build.py` (z cache OFF, jeśli plik istnieje).
5. Publikacja do katalogu serwowanego pod `/catalog`: najpierw baza, potem `version.json`.

Logi: `docker logs meditracker-catalog-1`.

**Cache OFF.** Zrzut ma ~1,5 GB, więc nie pobieramy go codziennie. Wynik `off.py` (mały TSV `off-supplements.tsv`) leży w osobnym wolumenie `meditracker-catalog-cache` pod `/cache`, żeby nie był publicznie dostępny (serwer wystawia tylko `/catalog`). Jeśli plik ma mniej niż 7 dni, nic się nie pobiera. W przeciwnym razie kontener pobiera zrzut do `/tmp`, uruchamia `off.py`, przenosi wynik do `/cache` i sprząta `/tmp`. Błąd odświeżenia nie przerywa builda (`OFF refresh failed, using previous cache if any`): używany jest poprzedni cache, a bez niego publikowany jest sam RPL.

Zabezpieczenia:
- Jeśli eksport ma mniej niż 15 000 produktów RPL (ucięty albo zepsuty plik), build kończy się błędem i nic nie jest publikowane. Suplementy do tego progu nie wchodzą.
- Klienci zostają wtedy na poprzedniej wersji.
- `off.py` kończy się błędem i nie nadpisuje poprzedniego cache, jeśli znajdzie mniej niż 5 000 suplementów (`MIN_SUPPLEMENTS`; w OFF jest ich ok. 33 tys.).
- Brak lub uszkodzony plik OFF to ostrzeżenie w logu (`OSTRZEŻENIE: pomijam suplementy OFF`) i publikacja samego RPL; awaria OFF nigdy nie blokuje publikacji RPL.

Lokalnie:
```bash
python catalog/test_build.py                       # z katalogu catalog/
python catalog/off.py en.openfoodfacts.org.products.csv.gz off-supplements.tsv
python catalog/build.py overall.xml out            # sam RPL
python catalog/build.py overall.xml out off-supplements.tsv
```

Komendy kontrolne (serwer):
```bash
docker logs meditracker-catalog-1 | tail -30
docker exec meditracker-catalog-1 ls -l /cache /catalog
curl -s https://kryzys-server.tail9dde62.ts.net:10000/catalog/version.json     # produkty_off, off_stan
curl -s https://kryzys-server.tail9dde62.ts.net:10000/catalog/off-supplements.tsv -o /dev/null -w '%{http_code}\n'   # ma być 404
```
Po pobraniu `leki.sqlite.gz` i rozpakowaniu:
```bash
sqlite3 leki.sqlite "SELECT zrodlo, count(*) FROM kod GROUP BY zrodlo; SELECT value FROM meta WHERE key = 'zrodlo';"
```

Stary release GitHub `katalog` nie jest już aktualizowany (workflow GitHub Actions został usunięty). Aplikacja korzysta wyłącznie z serwera.

## Czego katalog jeszcze nie zawiera

Wyroby medyczne, lista refundacyjna, ChPL dla CEN z EMA i dawkowania wyciągnięte z ChPL. Wszystkie te źródła opisuje [rpl.md](rpl.md).
