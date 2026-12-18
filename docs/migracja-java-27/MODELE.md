# Plany migracji modeli Core i Web

Wersja źródłowa to `6b244ac7`. Wynikiem osobnego wykonania planów A–D są dwa oddzielne pliki w prywatnym katalogu docelowym oraz dwa widoki JSON w pamięci. Kod nie przełącza działającej aplikacji. Ustawienia interfejsu nadal pochodzą z pliku [OpenBulletSettings.json](../../OpenBullet2.Core/Services/OpenBulletSettingsService.cs). Tabela `preferences` występuje jedynie w testach mechanizmu migracji.

| Plan | Dane wejściowe | Wynik | Warunek odbioru |
|---|---|---|---|
| A. Ustawienia lokalne | [OpenBulletSettings](../../OpenBullet2.Core/Models/Settings/OpenBulletSettings.cs) | Nowy dokument UTF-8 | Ponowny import daje ten sam dokument, wartości spoza zakresu pozostają w pliku lokalnym. |
| B. Wygląd | [CustomizationSettings](../../OpenBullet2.Core/Models/Settings/CustomizationSettings.cs) | [OBCustomizationSettingsDto](../../OpenBullet2.Web/Dtos/Settings/OBCustomizationSettingsDto.cs) | Widok zawiera dokładnie cztery pola. |
| C. Widok ograniczony | [GeneralSettings](../../OpenBullet2.Core/Models/Settings/GeneralSettings.cs) i wygląd | [SafeOpenBulletSettingsDto](../../OpenBullet2.Web/Dtos/Settings/SafeOpenBulletSettingsDto.cs) | Widok zawiera dwa obiekty i łącznie pięć pól skalarnych zgodnych z [klientem](../../openbullet2-web-client/src/app/main/dtos/settings/ob-settings.dto.ts). |
| D. Istniejąca baza Core | SQLite po migracjach EF Core | Nowa, sprawdzona kopia z zachowanym schematem | Zgodność historii, definicji SQL, wersji i liczby wierszy w obsługiwanych tabelach. |
| E. Motywy CSS | Katalog `Themes` i pole `CustomizationSettings.Theme` | Nowy katalog i lista [ThemeDto](../../OpenBullet2.Web/Dtos/Settings/ThemeDto.cs) | Nazwy są jednoznaczne, a pliki zgodne bajt po bajcie. |

## Przygotowanie

1. Przygotuj oddzielny prywatny katalog na chronionym nośniku z obsługą dowiązań twardych. Użyj nowych nazw plików. Wyniki lokalne są jawne i mogą zawierać prywatne dane.
2. Przed przeniesieniem wykonaj [kopie ustawień i SQLite](README.md#pełna-kopia-lokalnego-dokumentu) przez `SettingsBackup.save` i `DatabaseBackup.saveEncrypted`. Sprawdź je przez `verify` i `verifyEncrypted`, a odtworzenie przećwicz w osobnym katalogu. Jeśli używasz motywów CSS, wykonaj też [kopię motywów](#szyfrowana-kopia-motywów). Zapisz sumy, wersję aplikacji i datę w zaufanym rejestrze.
3. Dla próby użyj syntetycznych danych. Przy ostatecznym przejściu wstrzymaj zapisy przed pobraniem obu plików. JSON i SQLite nie mają wspólnej transakcji.

## Próba łączna A–D

[MigrationRehearsal.run](../../java/openbullet-migration/src/main/java/org/openbullet/migration/MigrationRehearsal.java) sprawdza wszystkie cztery plany bez publikacji wyników. Przez cały czas próby trzymaj pliki zamknięte i wstrzymaj zapisy. Obie bazy muszą być samodzielnymi plikami bez WAL, SHM i dziennika. Przygotuj niezależną, zaufaną bazę wzorcową opisaną w planie D. Metoda odrzuca ten sam plik pod inną nazwą, ale pochodzenie wzorca musi potwierdzić operator.

```java
var report = org.openbullet.migration.MigrationRehearsal.run(
        source.resolve("OpenBulletSettings.json"),
        source.resolve("OpenBullet.db"),
        trustedReference,
        privateWorkDirectory);
```

Próba porównuje dwa kolejne zapisy JSON bajt po bajcie i oba widoki Web przed ponownym importem i po nim. Następnie sprawdza schemat źródła, wykonuje plan D, weryfikuje sumę SHA-256 kopii i porównuje liczby wierszy osobno dla każdej tabeli. Raport zawiera tylko liczbę tabel i sumę wierszy (łącznie z historią EF, bez tabel wewnętrznych SQLite). Zgodność liczebności nie sprawdza wartości poszczególnych rekordów.

Pliki robocze są jawne. Metoda usuwa swój podkatalog po próbie, również przy wyjątku. Po przerwaniu procesu lub błędzie usuwania sprawdź prywatny katalog pod kątem pozostałości `.rehearsal-*`. [Testy integracyjne](../../java/openbullet-migration/src/test/java/org/openbullet/migration/MigrationRehearsalTest.java) korzystają z syntetycznej bazy.

### Próba z motywami

Gdy instalacja zawiera katalog `Themes`, użyj `runWithThemes`, aby objąć próbą plany A–E. Wstrzymaj też edycję arkuszy. Dla instalacji bez tego katalogu zachowaj wywołanie `run` z poprzedniego przykładu.

```java
var result = org.openbullet.migration.MigrationRehearsal.runWithThemes(
        source.resolve("OpenBulletSettings.json"),
        source.resolve("OpenBullet.db"),
        trustedReference,
        source.resolve("Themes"),
        privateWorkDirectory);
```

Próba odczytuje wybór motywu po ponownym imporcie JSON, kopiuje arkusze do katalogu roboczego i sprawdza ich zawartość bajt po bajcie. Porównuje też listę nazw oraz JSON dla administratora. Wynik zawiera raport SQLite w `database()`, liczbę arkuszy w `themeCount()` i stan wyboru w `selection()`. Nazwy i treść arkuszy pozostają poza raportem.

| Stan | Znaczenie |
|---|---|
| `PRESENT` | Nazwa jest zgodna co do znaku. Pusty plik również liczy się jako obecny. |
| `MISSING` | Brak wskazanego pliku. Przy braku pola w JSON sprawdzana jest nazwa `Default`. |
| `CASE_MISMATCH` | Różnica wielkości liter może zmienić wynik po przeniesieniu na inny system plików. Uzgodnij pisownię przed przełączeniem. |
| `UNSET` | Nazwa jest pusta lub zawiera tylko białe znaki. |

Wszystkie cztery stany pozwalają dokończyć próbę. Brak wskazanego katalogu, niedozwolona nazwa lub błąd kopiowania przerywa próbę. Po sukcesie lub wyjątku metoda usuwa również roboczy katalog arkuszy. Do trwałego przeniesienia plików służy [plan E](#e-motywy-css).

### Podpisana sesja kopii

[BackupSession](../../java/openbullet-migration/src/main/java/org/openbullet/migration/BackupSession.java) tworzy trzy zaszyfrowane archiwa w nowym katalogu i podpisuje manifest kluczem prywatnym Ed25519. Wstrzymaj zapisy na czas całej operacji. Pliki powstają kolejno, więc podpis nie gwarantuje wspólnej transakcji JSON, SQLite i CSS.

Dla skonfigurowanego hosta użyj [ApplicationBootstrap.prepare](../../java/openbullet-migration/src/main/java/org/openbullet/migration/ApplicationBootstrap.java). Przygotuj konfigurację raz, aby diagnostyka i tworzenie kopii korzystały z tych samych ścieżek.

```java
var prepared = ApplicationBootstrap.prepare(ApplicationBootstrap.Host.WEB, baseDirectory);
var started = prepared.start(DatabaseBackup.inspectSchema(trustedReference));
var session = prepared.createBackup(newDirectory, signingKey,
        settingsPassword, databasePassword, themesPassword);
UUID expectedId = session.id();
```

`prepare` odczytuje `appsettings.json` i zmienne środowiskowe, w tym `ConnectionStrings__DefaultConnection`. Wariant z trzecim argumentem przyjmuje własną mapę środowiska. Web wybiera bazę przez `DefaultConnection` względem katalogu bazowego aplikacji lub ze ścieżki bezwzględnej. Native wybiera `OpenBullet.db` z katalogu danych. W obu wariantach `OpenBulletSettings.json` oraz `Themes` pochodzą z katalogu danych. Brak wskazanej bazy przerywa zapis, nawet gdy inna baza istnieje obok ustawień.

Wywołanie `start` jest opcjonalną kontrolą diagnostyczną. Samo `createBackup` nie wymaga uruchomienia usługi ani wzorca schematu. Zmiana konfiguracji wymaga ponownego wywołania `prepare`. Obiekt przechowuje wybór ścieżek. Wstrzymaj zapisy i podmiany plików również pomiędzy diagnostyką a kopią.

Użyj prywatnego katalogu docelowego poza źródłami. Katalog nadrzędny kopii musi istnieć, a system plików musi obsługiwać dowiązania twarde. W katalogu bazy SQLite powstaje tymczasowy jawny plik. Istniejąca kopia ustawień w katalogu źródłowym pozostaje bez zmian.

Dotychczasowe wywołanie dla wspólnego katalogu zakłada nazwę `OpenBullet.db` obok ustawień i pomija konfigurację hosta. Oba warianty zachowują format OBM v1.

```java
var session = BackupSession.create(source, newDirectory, signingKey,
        settingsPassword, databasePassword, themesPassword);
UUID expectedId = session.id();
```

Zapisz `expectedId` w zaufanym rejestrze poza zestawem. Klucz prywatny przechowuj osobno. Przy odtwarzaniu pobierz oczekiwany identyfikator z rejestru i klucz publiczny Ed25519 z zaufanego źródła. Nie przyjmuj tych wartości z katalogu, który weryfikujesz. Po każdym użyciu wyczyść tablice haseł w bloku `finally`, jak w przykładzie poniżej.

```java
var selected = new BackupSession(directoryAfterTransfer, expectedId);
var report = selected.rehearse(trustedPublicKey, trustedReference, privateWorkDirectory,
        settingsPassword, databasePassword, themesPassword);
```

- Manifest `session.obm` powstaje na końcu. Zawiera nagłówek `OBM` z bajtem wersji 1, 16 bajtów UUID i trzy 32-bajtowe sumy SHA-256 szyfrogramów w kolejności `OpenBulletSettings.json.enc`, `OpenBullet.db.enc`, `Themes.obt`. Podpis Ed25519 obejmuje pierwsze 116 bajtów i zajmuje ostatnie 64 bajty.
- Próba sprawdza podpis i identyfikator, następnie kopiuje archiwa do prywatnego katalogu i porównuje sumy. Odszyfrowuje tylko sprawdzone kopie robocze. Zarezerwuj dodatkowo miejsce na cały zaszyfrowany zestaw. Po błędzie tworzenia sesji metoda próbuje usunąć nowy katalog. Po przerwaniu procesu odrzuć zestaw bez prawidłowego manifestu.
- Weryfikacja wykrywa również zamianę całego zestawu na inną poprawnie podpisaną sesję, o ile identyfikator pochodzi z niezależnego rejestru. Wcześniejsze zestawy bez manifestu obsługuje osobna metoda poniżej.

### Weryfikacja bez odszyfrowania

Po przeniesieniu zestawu wywołaj `selected.verify(trustedPublicKey)` albo użyj [VerifySession](../../java/openbullet-migration/src/main/java/org/openbullet/migration/VerifySession.java). Po zbudowaniu projektu wystarczą Java 27 i plik JAR modułu migracji. Przykład uruchomienia z katalogu `java` w Bash zakłada, że zmienne zawierają katalog kopii, identyfikator z niezależnego rejestru oraz ścieżkę do zaufanego klucza publicznego.

```bash
java -cp openbullet-migration/target/openbullet-migration-0.1.0-SNAPSHOT.jar \
  org.openbullet.migration.VerifySession "$BACKUP_DIR" "$EXPECTED_UUID" "$PUBLIC_KEY_DER"
```

Podaj UUID w formacie `xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx`. Klucz publiczny Ed25519 ma być zapisany w formacie X.509 SubjectPublicKeyInfo (44 bajty DER, jak w `publicKey.getEncoded()`). Narzędzie odrzuca dowiązania symboliczne do plików klucza, manifestu i archiwów.

| Kod wyjścia | Wynik |
|---|---|
| 0 | Podpis, identyfikator sesji i sumy trzech szyfrogramów są zgodne. |
| 1 | Weryfikacja zestawu nie powiodła się lub pliku zestawu nie można odczytać. |
| 2 | Błędne argumenty lub nieczytelny albo niepoprawny plik klucza. |

Weryfikator strumieniowo oblicza sumy SHA-256 bez zapisu plików roboczych. Nie wymaga haseł, klucza prywatnego, bazy wzorcowej ani bibliotek SQLite. Kontrola obejmuje tylko manifest i trzy wskazane archiwa. Nie potwierdza możliwości odszyfrowania ani poprawności danych po odtworzeniu. W tym celu wykonaj `selected.rehearse(...)`, które ponownie sprawdzi podpis i sumy podczas kopiowania.

### Próba z szyfrowanych kopii

`MigrationRehearsal.runEncrypted` odtwarza dane w katalogu roboczym i wykonuje plany A–E. Przygotuj pełną kopię dokumentu ustawień (`OBS`), kopię SQLite (`OBD`), archiwum motywów (`OBT`) oraz oddzielną, zamkniętą bazę wzorcową. Nazwy plików w przykładzie są umowne. Każde hasło aplikacja przekazuje w osobnej tablicy `char[]`.

```java
var archives = new MigrationRehearsal.EncryptedBackups(
        backups.resolve("OpenBulletSettings.json.enc"),
        backups.resolve("OpenBullet.db.enc"),
        backups.resolve("Themes.obt"));
try {
    var report = MigrationRehearsal.runEncrypted(archives, trustedReference,
            privateWorkDirectory, settingsPassword, databasePassword, themesPassword);
    // report.database(), report.themeCount(), report.selection()
} finally {
    java.util.Arrays.fill(settingsPassword, '\0');
    java.util.Arrays.fill(databasePassword, '\0');
    java.util.Arrays.fill(themesPassword, '\0');
}
```

Procedura sprawdza schemat bazy przy odtwarzaniu i porównuje liczbę odtworzonych motywów z wynikiem próby. Raport ma ten sam format co w `runWithThemes`. Stan `MISSING` lub `CASE_MISMATCH` wymaga sprawdzenia wyboru motywu. Kopie częściowe `OBA` i `OBP` nie zastępują pełnej kopii ustawień.

**Spójność zestawu bez manifestu.** Metoda `runEncrypted` nie sprawdza podpisu sesji. Uwierzytelnienie każdego archiwum potwierdza jego integralność. Trzy poprawne archiwa mogą pochodzić z różnych instalacji lub chwil. Przed próbą porównaj ich sumy z zaufanym rejestrem jednej sesji tworzenia kopii przy wstrzymanych zapisach.

**Dane tymczasowe.** Użyj prywatnego katalogu na chronionym nośniku z miejscem na odszyfrowane pliki oraz ich kopie migracyjne. Metoda usuwa swój katalog roboczy po sukcesie i przy wyjątku. Po awarii procesu lub błędzie usuwania sprawdź pozostałości `.rehearsal-*`. Aktywna instalacja nie jest potrzebna. [Testy](../../java/openbullet-migration/src/test/java/org/openbullet/migration/MigrationRehearsalTest.java) porównują raport z próbą na plikach źródłowych i sprawdzają sprzątanie po błędach odtwarzania i walidacji.

### Test z EF Core

[Generator testowy](../../java/tools/EmptyCore) wykonuje pięć migracji z repozytorium niezależnie dla dwóch pustych plików SQLite. Używa EF Core 10.0.7 i minimalnego kontekstu bez usług aplikacji. [EmptyCoreTest](../../java/openbullet-migration/src/test/java/org/openbullet/migration/EmptyCoreTest.java) porównuje schematy, wykonuje próbę na kopiach, sprawdza 9 tabel i 5 wierszy historii EF, a następnie porównuje pliki wejściowe z oryginałami bajt po bajcie.
Dla każdego z czterech wcześniejszych stanów schematu generator zatrzymuje się po odpowiednio 1, 2, 3 lub 4 migracjach. Zamyka połączenie, zachowuje bazę pośrednią i kończy aktualizację na jej kopii. Test sprawdza kolejno, czy Java odrzuca bazę pośrednią, usuwa pliki robocze i akceptuje kopię po aktualizacji przez EF. Schemat końcowy musi odpowiadać świeżej instalacji.

W CI wszystkie etapy wykonuje EF Core 10.0.7. Java nie uzupełnia brakujących migracji.

**Próba z historycznymi wersjami EF Core.** W osobnym teście na Linuksie cztery procesy .NET 10 otwierały kolejno tę samą pustą bazę. Każdy projekt zawierał migracje z repozytorium do wskazanego etapu włącznie i wywoływał `Database.Migrate()`. Wersje pakietu `Microsoft.EntityFrameworkCore.Sqlite` dobrano według adnotacji `ProductVersion` w plikach projektanta.

| Etap | Wersja EF Core | Liczba wpisów historii po etapie |
|---|---|---:|
| Pierwsza migracja | 5.0.8 | 1 |
| Druga migracja | 6.0.6 | 2 |
| Trzecia migracja | 8.0.6 | 3 |
| Dwie ostatnie migracje | 10.0.7 | 5 |

Końcowe definicje SQL były zgodne ze świeżą bazą, a kontrola integralności SQLite zakończyła się powodzeniem. Wszystkie procesy korzystały z `SQLitePCLRaw.bundle_e_sqlite3` 2.1.14. Dla EF Core 6 i 8 użyto odpowiednio `Microsoft.Extensions.Caching.Memory` 6.0.2 i 8.0.1. Próba nie obejmuje historycznych wersji natywnego SQLite, starszych środowisk .NET ani danych użytkowników.

**Test regresji w CI.** Generator odtwarza pięć zaobserwowanych wartości `ProductVersion` tylko w tymczasowej kopii `history.db`. Test `preservesHistoricalEfVersions` sprawdza każdą parę identyfikatora i wersji przed przeniesieniem i po nim. Wersja biblioteki może się różnić między wpisami. Warunki zgodności schematu i kolejności identyfikatorów pozostają takie same. CI nie wymaga instalacji starych pakietów EF Core.

CI wykonuje ten test w każdej konfiguracji. Lokalnie potrzebne są SDK .NET 10 i JDK 27. W Bash z katalogu głównego repozytorium uruchom poniższe polecenia. Generator odmawia nadpisania istniejących plików.

```bash
(
  set -e
  export EMPTY_CORE_FIXTURES
  EMPTY_CORE_FIXTURES=$(mktemp -d)
  trap 'rm -f "$EMPTY_CORE_FIXTURES"/{source,reference,history,stage-{1..4},resumed-{1..4}}.db && rmdir "$EMPTY_CORE_FIXTURES"' EXIT
  dotnet run --project java/tools/EmptyCore -- "$EMPTY_CORE_FIXTURES"
  cd java
  ./mvnw -B clean verify
)
```

## A–C. Dokument i widoki interfejsu

[SettingsMigration](../../java/openbullet-settings/src/main/java/org/openbullet/settings/SettingsMigration.java) wymaga przynajmniej jednej rozpoznanej sekcji. Weryfikuje składnię, powtórzone klucze, wielkość liter i typy obsługiwanych pól. Brakujące właściwości wyglądu otrzymują 24 wartości domyślne modelu C#. W sekcji ogólnej importer uzupełnia siedem właściwości. Cztery z nich pozostają wyłącznie w lokalnym dokumencie.

| Pole lokalne | Domyślna wartość | Pole w widoku ograniczonym |
|---|---|---|
| `GeneralSettings.Culture` | `"en"` | pominięte |
| `GeneralSettings.WarnConfigNotSaved` | true | pominięte |
| `GeneralSettings.WarnDangerousConfig` | true | pominięte |
| `GeneralSettings.UpdateChannel` | 0 (Release) | pominięte |
| `GeneralSettings.ConfigSectionOnLoad` | 2 | `generalSettings.configSectionOnLoad` |
| `GeneralSettings.DefaultJobDisplayMode` | 0 | `generalSettings.defaultJobDisplayMode` |
| `GeneralSettings.JobManagerUpdateInterval` | 1000 ms | `generalSettings.jobManagerUpdateInterval` |
| `CustomizationSettings.WordWrap` | false | `customizationSettings.wordWrap` |
| `CustomizationSettings.PlaySoundOnHit` | false | `customizationSettings.playSoundOnHit` |

W lokalnym JSON wartości wyliczeniowe pozostają liczbami. W widoku Web indeksy sekcji 0–6 odpowiadają kolejno `metadata`, `readme`, `stacker`, `loliCode`, `settings`, `cSharpCode` i `loliScript`. Tryby 0 i 1 odpowiadają `standard` i `detailed`. Nieznany indeks sekcji lub trybu przerywa przygotowanie. Widok B zawiera wyłącznie `theme`, `monacoTheme`, `wordWrap` i `playSoundOnHit`.

```java
var plan = SettingsMigration.prepare(Files.readString(source.resolve("OpenBulletSettings.json")));
var preferences = plan.localPreferences();
String appearance = plan.customizationWebJson();
String limited = plan.limitedWebJson();
plan.publish(staging.resolve("OpenBulletSettings.json"));
```

`localPreferences()` udostępnia język interfejsu, kanał aktualizacji oraz ustawienia ostrzeżeń o niezapisanych zmianach i potencjalnie niebezpiecznej konfiguracji. Import zachowuje tekst `Culture` bez normalizacji, również pusty ciąg. Nie zmienia ustawień regionalnych JVM. Oba ostrzeżenia wymagają wartości logicznych JSON. Brak pola uruchamia wartość domyślną, a jawne `null`, błędny typ lub nieprawidłowa wielkość liter powodują odrzucenie dokumentu. [Cztery przypadki referencyjne](../../java/openbullet-settings/src/test/resources/local-preferences.tsv) pochodzą z modelu `GeneralSettings` uruchomionego na .NET 10.

`updateChannel()` zwraca `RELEASE` (0), `STAGING` (1) lub `DISABLED` (2). Inny kod całkowity w zakresie Int32 daje `UNKNOWN`. Metoda `updateChannelCode()` zachowuje oryginalną liczbę również wtedy, gdy pochodzi z nowszej wersji Core. Import nie uruchamia sprawdzania aktualizacji.

Porównaj preferencje lokalne i oba widoki przed zapisem i po ponownym odczycie. W lokalnym pliku sprawdź zachowanie nieznanych pól oraz wartości null. Formatowanie JSON może się zmienić. Nie udostępniaj dokumentu lokalnego przez API. Widok B dotyczy tylko wyglądu. Pełny administracyjny kontrakt aplikacji i obsługa uprawnień pozostają poza tym etapem.

### Test zgodności widoków JSON

Każdy wiersz [wspólnego zestawu TSV](../../java/openbullet-settings/src/test/resources/safe-settings.tsv) zawiera trzy dokumenty JSON w kolejności danych lokalnych, widoku ograniczonego i widoku wyglądu. Szesnaście przypadków obejmuje wszystkie 14 par wartości `ConfigSection` i `JobDisplayMode`, ustawienia domyślne oraz zmieniony motyw Unicode z maksymalną wartością Int32 i syntetycznymi polami prywatnymi.

| Warstwa | Co sprawdza |
|---|---|
| [C#](../../java/tools/SettingsContracts/Program.cs) | Kompiluje źródła modeli Core i DTO Web. Mapster odwzorowuje dane, a System.Text.Json serializuje nazwy pól i wartości wyliczeń w camelCase. Porównanie pomija kolejność pól i sposób zapisu znaków Unicode. |
| [Java](../../java/openbullet-settings/src/test/java/org/openbullet/settings/SettingsMigrationTest.java) | Porównuje oba widoki z wzorcami przed zapisem i po ponownym imporcie pliku lokalnego. Sprawdza też brak znacznika danych prywatnych. |
| [TypeScript](../../java/tools/SettingsContracts/views.ts) | Importuje [typy Angular](../../openbullet2-web-client/src/app/main/dtos/settings/ob-settings.dto.ts). Sprawdza dokładny zestaw pól, typy, pokrycie wartości wyliczeń oraz zgodność dwóch wspólnych flag. Odrzuca dodatkowe pola, nieznane wartości, błędne typy i null. |

Uruchom z katalogu głównego repozytorium na .NET 10, JDK 27 i Node.js 22. Na Windows użyj `mvnw.cmd`.

```sh
dotnet run --project java/tools/SettingsContracts -- --check
./java/mvnw -f java/pom.xml -pl openbullet-settings -Dtest=SettingsMigrationTest test
npm exec --yes --package=typescript@5.4.5 -- tsc --strict --target ES2022 --module commonjs --rootDir . --outDir java/tools/SettingsContracts/obj/ts java/tools/SettingsContracts/views.ts
node java/tools/SettingsContracts/obj/ts/java/tools/SettingsContracts/views.js
```

Po świadomej zmianie kontraktu opcja `--write` zamiast `--check` odtwarza TSV. Sprawdź różnice przed zatwierdzeniem. CI tylko odczytuje wzorce. Narzędzie C# powtarza wybrane reguły [mapowania Web](../../OpenBullet2.Web/Utils/WebMapperConfig.cs) i [serializacji MVC](../../OpenBullet2.Web/Program.cs). Przy zmianie tych reguł sprawdź też konfigurację narzędzia. Testy dotyczą danych JSON i nie uruchamiają serwera HTTP ani aplikacji Angular.

## D. Przeniesienie zgodnego schematu Core

[DatabaseMigration.forCurrentCore](../../java/openbullet-database/src/main/java/org/openbullet/database/DatabaseMigration.java) przyjmuje wzorzec z zamkniętej bazy referencyjnej przygotowanej niezależnie dla tej samej wersji Core. Wymaga pięciu identyfikatorów z [migracji EF Core](../../OpenBullet2.Core/Migrations) w kolejności ich znaczników czasu.

```java
var expected = DatabaseBackup.inspectSchema(trustedReference);
var transfer = DatabaseMigration.forCurrentCore(expected);
Path output = staging.resolve("OpenBullet.db");
String digest = transfer.migrate(source.resolve("OpenBullet.db"), output);
DatabaseBackup.verify(output, digest);
```

Plan porównuje schemat spójnej kopii z wzorcem przed publikacją. Różnice w historii, `application_id`, `user_version` lub definicjach SQL zatrzymują próbę. Nie generuje DDL, nie dopisuje brakujących wpisów EF i nie zmienia danych. Starsze lub nowsze wersje wymagają osobnego planu. Kopia fizyczna zachowuje wszystkie tabele. Przeniesienie pliku nie oznacza dostępności ich modeli i repozytoriów w Javie.

### Próba odtworzenia po zmianie schematu

[Testy migracji SQLite](../../java/openbullet-database/src/test/java/org/openbullet/database/DatabaseMigrationTest.java) obejmują osobny przykład na trzech syntetycznych rekordach tabeli `preferences`. Ta tabela służy wyłącznie do testów biblioteki. Plan D zachowuje schemat Core.

1. Test migruje kopię, weryfikuje sumę SHA-256, tworzy zaszyfrowane archiwum i sprawdza jego autentyczność. Następnie usuwa jawną kopię po migracji.
2. Odtwarza archiwum do roboczej bazy ze starszym schematem. Wymaga zgodności zawartości archiwum z nowym wzorcem. Sprawdza identyfikatory wierszy, w tym wartość przekraczającą 32 bity, tekst Unicode, znak nowej linii, pusty tekst, BLOB, pusty BLOB, NULL i wartość nowej kolumny.
3. Sprawdza zaszyfrowaną kopię poprzedniego stanu zwróconą przez `restoreEncrypted`. Odtwarza ją do nowego pliku ze starym wzorcem i porównuje z oryginałem bajt po bajcie.

Osobny test wymaga odrzucenia starszego archiwum przy wskazaniu nowego wzorca. Kontroluje sumę bazy docelowej i brak dodatkowych plików po odmowie. Te kontrole wartości dotyczą danych testowych. Raport `MigrationRehearsal` nadal porównuje liczebność tabel.

## E. Motywy CSS

[ThemeStore](../../java/openbullet-settings/src/main/java/org/openbullet/settings/ThemeStore.java) przenosi lokalne arkusze obsługiwane przez [ThemeService](../../OpenBullet2.Web/Services/ThemeService.cs). Przed przeniesieniem możesz wykonać [próbę z motywami](#próba-z-motywami). Kopie JSON i SQLite nie obejmują plików CSS.

```java
var themes = new ThemeStore(source.resolve("Themes"));
var appearance = CustomizationSettings.fromDocument(
        Files.readString(source.resolve("OpenBulletSettings.json")));
var copy = themes.copyTo(staging.resolve("Themes"));
String adminList = copy.webJson();
byte[] selectedCss = copy.selected(appearance);
```

Użyj prywatnych katalogów i wstrzymaj zapisy na czas kopiowania. Katalog źródłowy musi istnieć, a docelowy musi być nowy. Metoda tworzy go bezpośrednio, więc w trakcie kopiowania może być widoczny częściowy wynik. Po błędzie próbuje usunąć utworzone pliki i katalog. Po przerwaniu procesu sprawdź pozostałości przed ponowieniem próby.

- `names()` zwraca posortowane nazwy plików z końcówką `.css` z najwyższego poziomu katalogu. `webJson()` tworzy listę obiektów z samym polem `name`. Ograniczony widok ustawień pozostaje bez zmian.
- `read` i `save` przyjmują nazwę bez rozszerzenia. Zapis zastępuje pojedynczy arkusz atomowo. `selected` odczytuje nazwę z ustawień (domyślnie `Default`). Dla pustej nazwy lub brakującego arkusza zwraca pustą tablicę bajtów. Błędy odczytu pozostają widoczne.
- Java odrzuca m.in. dowiązania symboliczne do arkuszy, ścieżki, nazwy urządzeń Windows, kolizje wielkości liter przy zapisie i kopiowaniu oraz dodatkowy fragment `.css` w nazwie. W C# usunięcie takiego fragmentu może zmienić nazwę zwracaną przez listę.
- Biblioteka kopiuje surowe bajty. Przed udostępnieniem w przeglądarce używaj tylko zaufanych arkuszy. Moduł nie uruchamia serwera HTTP ani nie sprawdza treści CSS.

[Testy](../../java/openbullet-settings/src/test/java/org/openbullet/settings/ThemeStoreTest.java) porównują listę dla `Default`, `Noc.2` i `Łąka` z wynikiem osobnej próby w .NET 10 po posortowaniu nazw bez rozróżniania wielkości liter.

### Szyfrowana kopia motywów

[ThemeBackup](../../java/openbullet-settings/src/main/java/org/openbullet/settings/ThemeBackup.java) zapisuje nazwy i zawartość wszystkich arkuszy obsługiwanych przez `ThemeStore`. Przykład zakłada, że aplikacja przekazała hasło w tablicy `char[]`. Katalogi `backups` i `staging` muszą już istnieć. Wstrzymaj zapisy do katalogu źródłowego na czas tworzenia kopii.

```java
Path archive = backups.resolve("Themes.obt");
try {
    ThemeBackup.save(source.resolve("Themes"), archive, passphrase);
    int count = ThemeBackup.verify(archive, passphrase);
    int restored = ThemeBackup.restore(archive, passphrase, staging.resolve("Themes"));
} finally {
    java.util.Arrays.fill(passphrase, '\0');
}
```

- `save` publikuje nowy plik przez dowiązanie twarde w katalogu kopii. Dla każdej kolejnej kopii wybierz nową nazwę. Pliki z innych katalogów, podkatalogi i pliki bez końcówki `.css` pozostają poza archiwum.
- `verify` sprawdza uwierzytelnienie i strukturę bez zapisu. `restore` powtarza kontrolę przed utworzeniem nowego katalogu. Obie metody zwracają liczbę arkuszy. Prawidłowa kopia pustego katalogu daje wynik 0. Istniejący katalog docelowy pozostaje bez zmian.
- Archiwum jest przetwarzane w pamięci. Limity wynoszą 4096 plików i 32 MiB łącznie z metadanymi przed szyfrowaniem. Odtworzone arkusze są jawne. W razie błędu zapisu biblioteka próbuje usunąć utworzone pliki. Po awarii procesu sprawdź zawartość katalogu roboczego.
- Format `OBT` w wersji 1 korzysta z [parametrów szyfrowania pełnej kopii ustawień](README.md#pełna-kopia-lokalnego-dokumentu) i odrębnego uwierzytelnionego nagłówka. Zaszyfrowana część zawiera liczbę wpisów, a dla każdego wpisu długość nazwy w bajtach, nazwę UTF-8 bez rozszerzenia, długość arkusza i jego bajty. Liczby są nieujemnymi 32-bitowymi liczbami całkowitymi w kolejności big-endian.

[Testy](../../java/openbullet-settings/src/test/java/org/openbullet/settings/ThemeBackupTest.java) obejmują puste pliki, Unicode, błędy zapisu, wadliwe długości, niebezpieczne nazwy i próbę odtworzenia archiwum innego typu.

## Odbiór i powrót

- Zapisz wynik testów, sumy plików i różnice danych w protokole próby. Sprawdź w szczególności liczby rekordów, klucze, Unicode i NULL. Porównanie danych biznesowych pozostaje osobnym krokiem.
- Gdy którakolwiek część zawiedzie, zatrzymaj przełączenie. Zachowaj źródło i użyj nowego katalogu dla kolejnej próby. Po udanej weryfikacji tylko jedna wersja aplikacji powinna przyjmować zapisy.
- Przed pierwszym zapisem w nowej wersji można wrócić do oryginalnego katalogu. Późniejsze zmiany trzeba uzgodnić przed powrotem. W razie utraty źródła odtwórz zweryfikowane kopie do pustego katalogu i ponów kontrolę.

[Testy SQLite](../../java/openbullet-database/src/test/java/org/openbullet/database/DatabaseMigrationTest.java) używają syntetycznej struktury z rzeczywistymi identyfikatorami EF. Nie potwierdzają zgodności pełnej bazy produkcyjnej.
