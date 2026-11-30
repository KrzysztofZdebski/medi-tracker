# Model danych medi-tracker

Projekt bazy danych aplikacji (Kotlin, Android, SQLite). 


| Plik | Zawartość |
|---|---|
| [`schema/catalog_db.sql`](schema/catalog_db.sql) | katalog leków z RPL (tylko do odczytu) |
| [`schema/user_db.sql`](schema/user_db.sql) | dane użytkownika (harmonogramy, historia, zapasy, cache) |
| [`schema/queries.sql`](schema/queries.sql) | kluczowe zapytania: skan, wyszukiwanie, agenda dnia, oznaczenie dawki, stan zapasu |

## Najważniejsze decyzje

1. **Przetwarzanie lokalne, opcjonalne konto.** Dane użytkownika są przetwarzane na telefonie. Konto jest opcjonalne. Dla użytkownika, który je założył, kopia zapasowa jest szyfrowana end-to-end na telefonie, więc na serwerze leży tylko szyfrogram (patrz §2). Jedyną kopią poza urządzeniem jest szyfrowana kopia konta; Android Auto Backup jest wyłączony (`allowBackup="false"`). 
2. **SQLite przez Room na telefonie, backend tylko do kont i kopii.** Lokalna baza to nadal Room. Serwer `server/` (Rust, axum, SQLite) działa na domowym serwerze autorów za Tailscale Funnel. Przechowuje e-mail, hashe i szyfrogram kopii, a także buduje katalog leków (szczegóły: [server/README.md](../server/README.md)).
3. **Dwa pliki bazy:**
   - `catalog.db`: katalog z RPL, tylko do odczytu, podmieniany w całości;
   - `user.db`: dane użytkownika.
   
   Aktualizacja katalogu nigdy nie dotyka danych użytkownika.
4. **Katalog budujemy z eksportu XML RPL i dostarczamy razem z aplikacją.** Nie odpytujemy API przy każdym skanie. Powód jest twardy: API JSON nie zwraca opakowań, więc nie podaje liczby tabletek w pudełku (`rpl.md`, sekcja o API). Bez tego nie działa śledzenie zapasów, jedna z głównych funkcji z karty projektu. Do tego API jest nieudokumentowane, a skan z katalogu działa w 100% offline.
5. **API JSON RPL to tylko fallback** dla kodów, których nie ma w lokalnym katalogu, czyli opakowań nowszych niż snapshot. Odpowiedzi trafiają do cache w `barcode_lookup_cache`.
6. **Zapas jako dziennik ruchów (ledger), a nie licznik.** Stan to `SUM(delta)`, więc każdą zmianę da się wyjaśnić i cofnąć.
7. **Zalecenie lekarza (`schedule`) i dawkowanie z ulotki (`leaflet_dosage`) to osobne byty.** Nigdy nie nadpisujemy jednego drugim.

---

## 1. Architektura

**Komponenty:**
- **Potok katalogu:** kontener `catalog` na serwerze mediTracker (codziennie o 05:17 UTC; wcześniej GitHub Actions) pobiera `overall.xml` z RPL i uruchamia `catalog/build.py`. Opcjonalnie dociąga też CSV z komunikatami bezpieczeństwa oraz PDF-y ChPL i EMA dla `dosage_guideline`. Wynikiem są pliki `leki.sqlite.gz` i `version.json`, które serwer udostępnia pod `/catalog/`. Potok przetwarza wyłącznie publiczne dane z RPL, bez danych osobowych.
- **Telefon:**
  - `catalog.db`: początkowo kopiowany z assets APK, później podmieniany przez Worker;
  - `user.db`: Room, tryb WAL; wersja 2 dodaje kolumnę `kind` (`Drug`/`Supplement`) w `medication` i `med_kind` w `history_entry` (migracja `MIGRATION_1_2`, schematy w `android/app/schemas/`);
  - konto (opcjonalne): plik `account.xml` z tokenem sesji i kluczem danych (DEK), zaszyfrowanymi kluczem z Android Keystore;
  - warstwa repozytoriów, z której korzystają UI, powiadomienia i skaner.
  
  Do sieci aplikacja wychodzi w trzech sytuacjach: do serwera mediTracker (konto, kopia zapasowa, aktualizacja katalogu) i, dla kodów spoza katalogu, do Open Food Facts (zapytanie na żywo opisane w [catalog.md](catalog.md)). Skanowanie i przypomnienia działają bez sieci i bez konta.

### Katalog (`catalog.db`)

- **Budowa.** Skrypt (Python, bo analiza w `rpl.md` już tak powstała) parsuje XML według zakresu z `rpl.md`: `ludzki`, GTIN niepusty.
  - **Wykreślone opakowania zostawiamy** z `is_deleted = 1`, bo użytkownik może mieć w domu stare pudełko.
  - Normalizuje GTIN do 14 cyfr, zamienia `"brak"` i `"-"` na NULL, parsuje liczby z przecinkiem i liczy `pack_qty_x1000` z `jednostkaOpakowania`.
  - Dla IR wylicza `reference_product_id` (klucz: INN + moc bez spacji + postać, trafia w ok. 85% przypadków).
  - Zapisuje `catalog_meta.source_as_of = stanNaDzien`.
- **Rozmiar (szacunek do zmierzenia).** Ok. 19 tys. produktów i 64 tys. opakowań to rząd 10–20 MB bez kompresji i kilka MB w APK. Jeśli to za dużo, URL-e ulotek i ChPL można wyliczać z `rpl_internal_id` zamiast je przechowywać (wzorzec w `rpl.md`).
- **Dostarczenie.** `Room.databaseBuilder(...).createFromAsset("catalog.db")`.
- **Aktualizacja.** `PeriodicWorkRequest` raz dziennie, tylko przez Wi-Fi i gdy bateria nie jest niska:
  1. Pobierz `version.json` (`{schema, stan_na_dzien, sha256, size}`, patrz [catalog.md](catalog.md)). Jeśli `stan_na_dzien` jest ten sam co lokalnie, zakończ.
  2. Pobierz plik do katalogu tymczasowego. Sprawdź `sha256`, wynik `PRAGMA quick_check` i zgodność `schema`.
  3. Zamknij instancję Room katalogu, podmień plik atomowo (`rename`) i otwórz go ponownie.
  4. Wyczyść cache przez `ATTACH`: `DELETE FROM barcode_lookup_cache WHERE status = 'NOT_FOUND' OR gtin IN (SELECT gtin FROM cat.barcode)`. Nowy katalog ma pierwszeństwo przed cache.
- **Licencja CC BY 4.0.** Każdy ekran z danymi RPL pokazuje: „Źródło: RPL, URPL / CeZ, stan na {source_as_of}”. Dla leku użytkownika data jest zapamiętana w `medication.rpl_source_as_of`.

### Dane użytkownika (`user.db`)

- Room w trybie WAL (domyślnym dla Room). Każdy zapis wieloetapowy, np. „przyjęto dawkę” plus „zdejmij z zapasu”, wykonujemy w jednej `@Transaction`.
- **Przypomnienia.** Wystąpień dawek nie zapisujemy z wyprzedzeniem. Raz na dobę Worker wylicza najbliższe 24–48 h zapytaniem Q4 i ustawia alarmy przez `AlarmManager.setExactAndAllowWhileIdle`. To samo dzieje się po `BOOT_COMPLETED`, po zmianie strefy czasowej i po edycji harmonogramu. `requestCode` alarmu jest deterministyczny (hash `slot_id` + data), więc da się go nadpisać lub anulować bez osobnej tabeli.
- **Pominięte dawki.** Gdy okno dawki minie (np. po 2 h), Worker wstawia `dose_log` ze statusem `MISSED` i `source = 'AUTO'`.

---

## 2. Przetwarzanie lokalne a RODO

Dane o przyjmowanych lekach to dane o zdrowiu, czyli szczególna kategoria danych (art. 9 RODO).

RODO nie zabrania trzymania ich w chmurze, gdzie podstawą może być wyraźna zgoda, jednak wtedy autorzy aplikacji stają się administratorem takich danych, co pociąga za sobą odpowiedzialność za nie. Na ten moment lepiej tego uniknąć.

Aplikacja nadal przetwarza dane lokalnie i działa w pełni bez konta i bez sieci. Konto jest opcjonalne. Kopia na serwerze powstaje tylko dla użytkownika, który się zarejestrował, i jest szyfrowana na telefonie:
- klucz danych (DEK, losowe 256 bitów) szyfruje kopię algorytmem AES-256-GCM; nie opuszcza telefonu w postaci jawnej;
- klucz hasła powstaje z hasła przez Argon2id, potem HKDF, i zawija DEK (slot 1);
- kod odzyskiwania (losowy, pokazywany raz przy rejestracji) zawija ten sam DEK drugi raz (slot 2);
- serwer dostaje tylko e-mail, hashe kluczy uwierzytelniania (`auth_key`, `recovery_auth`), oba zawinięte klucze i szyfrogram kopii. Nie zna hasła, kodu odzyskiwania ani DEK, więc nie może odczytać nazw leków, harmonogramów ani historii.

Dzięki temu ryzyko RODO jest niskie. Wyciek bazy serwera nie ujawnia danych o lekach, a serwer nie przechowuje danych o zdrowiu w postaci jawnej. Serwer nadal przetwarza zwykłe dane osobowe (e-mail), dlatego nie zapisuje adresów IP, modeli telefonów ani analityki. Utrata hasła i kodu odzyskiwania oznacza utratę kopii; to świadoma decyzja.

Katalog leków jest budowany z publicznych danych RPL, bez danych osobowych, więc jego przeniesienie na serwer nie zmienia tej oceny.


### Kopia zapasowa

Android Auto Backup (kopia na Dysku Google) jest wyłączony (`android:allowBackup="false"`). Kopią zapasową jest wyłącznie szyfrowana kopia konta (opcjonalnego). Powód: Auto Backup przywracał po reinstalacji bazę i ustawienia niezależnie od konta, więc dane usunięte przy wylogowaniu mogły wrócić z Dysku Google. Użytkownik bez konta po reinstalacji zaczyna od zera.




## 3. Tabele i relacje

Linia ciągła oznacza klucz obcy. Linia przerywana oznacza miękką referencję do drugiego pliku (`catalog.db`); SQLite jej nie wymusza.

### `catalog.db`

```mermaid
erDiagram
    product ||--o{ package : "ma opakowania"
    package ||--o{ package_unit : "zawartość"
    package ||--o{ barcode : "kody do skanowania"
    product ||--o{ active_substance : "skład"
    product ||--o{ product_atc : "klasyfikacja ATC"
    product ||--o{ product_route : "drogi podania"
    product ||--o{ educational_material : "materiały"
    product ||--o{ dosage_guideline : "dawkowanie z ulotki"
    product |o--o{ product : "IR -> polski odpowiednik"
    product ||--|| product_fts : "wyszukiwanie"

    catalog_meta {
        TEXT key PK
        TEXT value
    }
    product {
        INTEGER id PK
        INTEGER rpl_internal_id
        TEXT name
        TEXT common_name
        TEXT strength_text
        TEXT form
        TEXT procedure_type
        INTEGER reference_product_id FK
    }
    package {
        INTEGER id PK
        INTEGER product_id FK
        TEXT availability
        INTEGER is_deleted
        INTEGER pack_qty_x1000
        TEXT pack_unit
    }
    package_unit {
        INTEGER package_id PK, FK
        INTEGER ordinal PK
        TEXT container_type
        TEXT capacity_text
        TEXT capacity_unit
    }
    barcode {
        TEXT gtin PK
        INTEGER package_id PK, FK
        TEXT kind
    }
    active_substance {
        INTEGER product_id PK, FK
        INTEGER ordinal PK
        TEXT name
        REAL amount_value
        TEXT amount_unit
    }
    product_atc {
        INTEGER product_id PK, FK
        TEXT atc_code PK
    }
    product_route {
        INTEGER product_id PK, FK
        TEXT route PK
    }
    educational_material {
        INTEGER product_id PK, FK
        INTEGER ordinal PK
        TEXT audience
        TEXT url
    }
    dosage_guideline {
        INTEGER id PK
        INTEGER product_id FK
        TEXT population
        INTEGER dose_min_x1000
        INTEGER dose_max_x1000
        INTEGER max_daily_dose_x1000
        TEXT text_verbatim
    }
    product_fts {
        INTEGER docid PK, FK
        TEXT name
        TEXT common_name
        TEXT substances
    }
```

### `user.db`

```mermaid
erDiagram
    profile ||--o{ day_period : "pory dnia"
    profile ||--o{ medication : "leki"
    profile ||--o{ user_barcode : "moje kody"
    medication ||--o{ schedule : "zalecenia"
    schedule |o--o{ schedule : "zastępuje"
    schedule ||--o{ schedule_slot : "godziny i dawki"
    day_period |o--o{ schedule_slot : "pora dnia"
    medication ||--o{ dose_log : "historia"
    schedule |o--o{ dose_log : "według zalecenia"
    schedule_slot |o--o{ dose_log : "wystąpienie"
    medication ||--o{ stock_batch : "pudełka"
    medication ||--o{ stock_movement : "ruchy zapasu"
    stock_batch |o--o{ stock_movement : "z pudełka"
    dose_log |o--o| stock_movement : "zużycie"
    medication ||--o{ leaflet_dosage : "dawkowanie z ulotki"
    medication ||--o{ prescription : "recepty"
    medication ||--o{ user_barcode : "mapowanie kodu"
    catalog_product |o..o{ medication : "rpl_product_id"
    catalog_package |o..o{ stock_batch : "rpl_package_id"
    catalog_package |o..o{ user_barcode : "rpl_package_id"

    profile {
        TEXT id PK
        TEXT name
        INTEGER is_default
    }
    day_period {
        TEXT id PK
        TEXT profile_id FK
        TEXT name
        INTEGER time_of_day_min
    }
    medication {
        TEXT id PK
        TEXT profile_id FK
        TEXT origin
        INTEGER rpl_product_id
        TEXT display_name
        TEXT dose_unit
        INTEGER refill_threshold_days
        INTEGER archived_at
    }
    schedule {
        TEXT id PK
        TEXT medication_id FK
        TEXT recommended_by
        TEXT recurrence_type
        TEXT start_date
        TEXT end_date
        TEXT supersedes_schedule_id FK
    }
    schedule_slot {
        TEXT id PK
        TEXT schedule_id FK
        TEXT day_period_id FK
        INTEGER time_of_day_min
        INTEGER dose_qty_x1000
    }
    dose_log {
        TEXT id PK
        TEXT medication_id FK
        TEXT schedule_id FK
        TEXT slot_id FK
        TEXT scheduled_date
        TEXT status
        INTEGER taken_qty_x1000
        INTEGER taken_at
    }
    stock_batch {
        TEXT id PK
        TEXT medication_id FK
        INTEGER rpl_package_id
        TEXT gtin
        TEXT serial_no
        TEXT expiry_date
        INTEGER initial_qty_x1000
    }
    stock_movement {
        TEXT id PK
        TEXT medication_id FK
        TEXT batch_id FK
        TEXT dose_log_id FK
        INTEGER delta_qty_x1000
        TEXT reason
    }
    leaflet_dosage {
        TEXT id PK
        TEXT medication_id FK
        INTEGER catalog_guideline_id
        INTEGER dose_min_x1000
        INTEGER dose_max_x1000
        TEXT text_verbatim
    }
    prescription {
        TEXT id PK
        TEXT medication_id FK
        TEXT issued_date
        TEXT valid_until_date
    }
    user_barcode {
        TEXT profile_id PK, FK
        TEXT gtin PK
        TEXT medication_id FK
        INTEGER rpl_package_id
    }
    barcode_lookup_cache {
        TEXT gtin PK
        TEXT status
        INTEGER rpl_internal_id
        INTEGER expires_at
    }
    catalog_product {
        INTEGER id PK
    }
    catalog_package {
        INTEGER id PK
    }
```



## 4. Skanowanie kodu i cache

### 4.1 Co skanujemy

- **EAN-13 z pudełka.** Dopełniamy zerem do 14 cyfr i sprawdzamy cyfrę kontrolną (mod 10), zanim odpytamy bazę.
- **GS1 DataMatrix (kod 2D).** Leki na receptę w UE mają go od 2019 roku (dyrektywa o sfałszowanych lekach, FMD). Kod zawiera:
  - AI `(01)`: GTIN-14;
  - AI `(17)`: datę ważności;
  - AI `(10)`: numer serii;
  - AI `(21)`: numer seryjny.
  
  ML Kit Barcode Scanning czyta DataMatrix, więc przy dodawaniu pudełka `stock_batch` wypełnia się sam: data ważności, seria i numer seryjny, który chroni przed podwójnym dodaniem. Pola o zmiennej długości rozdziela znak FNC1 / GS (`\u001D`).
- **Wielokrotne odczyty.** Kamera zwraca ten sam kod wiele razy na sekundę. Wynik przyjmujemy dopiero po dwóch identycznych odczytach z rzędu, a równoległe zapytania o ten sam GTIN łączymy w jedno (mapa `gtin → Deferred`).

### 4.2 Kolejność wyszukiwania

1. **Normalizacja i walidacja GTIN.** Kod z błędną cyfrą kontrolną odrzucamy od razu.
2. **`user.user_barcode`** (profil + GTIN). Trafienie oznacza lek, który użytkownik już powiązał z tym kodem, np. suplement. Bez sieci.
3. **`catalog.barcode` złączone z `package` i `product`** (zapytanie Q1). Bez sieci.
   - Jeden wynik: pokazujemy kartę leku.
   - Kilka wyników: użytkownik wybiera, a wybór zapisujemy w `user_barcode`, żeby następnym razem nie pytać.
4. **`user.barcode_lookup_cache`**:
   - ważny wpis FOUND: karta leku z danych w cache; wielkość opakowania wpisuje użytkownik, bo API jej nie podaje;
   - ważny wpis NOT_FOUND: od razu formularz ręczny, bez sieci;
   - przeterminowany wpis FOUND: pokazujemy dane z cache i odświeżamy je w tle (stale-while-revalidate).
5. **API JSON RPL** (`?eanGtin=…&size=5`), tylko gdy kod nie ma ważnego wpisu w cache:
   - online: wynik zapisujemy w cache;
   - offline: wpis dostaje status PENDING, a WorkManager odpyta API, gdy pojawi się sieć. Użytkownik od razu dostaje formularz ręczny. Gdy odpowiedź przyjdzie, aplikacja zaproponuje połączenie wpisu z lekiem z RPL.
6. **Formularz ręczny.** Tworzy `medication` z `origin = MANUAL` i wpis w `user_barcode`.

Kroki 2–3 obsłużą praktycznie każdy skan leku dostępnego w Polsce, w pełni offline. Do sieci trafiają tylko kody spoza snapshotu: opakowania nowsze niż katalog oraz produkty spoza RPL. RPL nie obejmuje suplementów diety ani wyrobów medycznych, a użytkownicy będą je skanować. Suplementy z Open Food Facts są doklejone do tego samego pliku katalogu (`kod.zrodlo = 'off'`, ujemne ID, patrz [catalog.md](catalog.md)), więc Q1 zwraca je offline; wyroby medyczne i suplementy spoza OFF po pierwszym razie trafiają do `user_barcode`.

### 4.3 Zasady cache (`barcode_lookup_cache`)

| Status | Kiedy | Ważność | Co dalej |
|---|---|---|---|
| FOUND | API zwróciło od jednego do kilku produktów | 30 dni, potem odświeżenie w tle | usuwany, gdy nowy katalog zawiera ten GTIN (katalog ma pierwszeństwo) |
| NOT_FOUND | `totalElements = 0` | 7 dni | czyszczony przy każdej aktualizacji katalogu |
| PENDING | brak sieci | do skutku | WorkManager z ograniczeniem `CONNECTED` |
| ERROR | timeout, 5xx albo podejrzana odpowiedź | nie liczy się jako odpowiedź | ponawianie z rosnącym odstępem (1 min … 1 h), maksymalnie N prób |

**Pułapka z `rpl.md`:** API po cichu ignoruje nieznany parametr i wtedy zwraca całą bazę. Odpowiedź, w której `totalElements` przekracza kilka, traktujemy jako ERROR, nigdy jako FOUND.

---

## 5. Sugerowane dawkowanie z ulotki obok zalecenia lekarza

- **Dwie warstwy danych:**
  - `catalog.dosage_guideline`: wytyczne producenta wyciągnięte w potoku katalogu z sekcji 4.2 ChPL, z ulotki albo z EPAR. Dla CEN źródłem jest EMA, dla IR polski odpowiednik (`reference_product_id`, zapytanie Q3).
  - `user.leaflet_dosage`: kopia z katalogu albo wpis użytkownika, którą użytkownik może poprawić.
- **Dane liczbowe razem z dosłownym tekstem.** Pola liczbowe pozwalają czytelnie zestawić „Lekarz: 1 tabl. 2× dziennie” z „Ulotka: 1–2 tabl., maks. 8 tabl./dobę”. Zawsze towarzyszy im `text_verbatim`, bo parser może się pomylić, a `verified` mówi, czy ktoś wynik sprawdził.
- **Ostrożnie z logiką.** `rpl.md` zauważa, że *obliczanie* dawek albo ostrzeganie może podpaść pod MDR (oprogramowanie jako wyrób medyczny). Schemat pozwala w przyszłości porównać `schedule_slot` z `max_daily_dose_x1000`, ale **w v1 rekomenduję tylko wyświetlanie obu wartości obok siebie, bez automatycznych ostrzeżeń.** Włączenie ostrzeżeń to decyzja regulacyjna, nie techniczna.
- **Bez hostowania ulotek.** Przechowujemy link do PDF w RPL lub EMA oraz wyciągnięte dane ze źródłem i datą.
