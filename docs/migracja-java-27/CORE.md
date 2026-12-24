# Modele OpenBullet2.Core i ich zależności

Źródła C# zinwentaryzowano w wersji `8a0b0e8f`. Tabela uwzględnia późniejsze zmiany w Javie. Analiza obejmuje 53 typy w 47 plikach. Katalog `Models` zawiera 44 typy w 38 plikach, `Entities` osiem klas, a `Options` jedną klasę. Pozostałe 57 plików C# w Core obejmuje m.in. usługi, repozytoria i migracje EF. Uwzględniamy je jako zależności. Modele Web i RuriLib mają osobny zakres.

**Katalog danych i ścieżkę SQLite ustalamy osobno.** W wersji Web zmiana katalogu danych może pozostawić bazę w dotychczasowym miejscu. Narzędzie uruchomione na nowym katalogu może wtedy odczytać inny plik o tej samej nazwie.

## Pokrycie w Javie 27

Każdy typ należy do jednej grupy. Liczymy obsługę danych przez kod Javy. Samo zachowanie obiektu w JSON lub tabeli w kopii SQLite nie oznacza obsługi modelu. Liczby nie mierzą pracochłonności migracji całej aplikacji.

| Stan | Liczba | Typy lub zakres |
|---|---:|---|
| Wszystkie właściwości w lokalnym JSON | 1 | `CustomizationSettings` |
| Częściowe mapowanie lub odczyt na potrzeby widoku | 4 | `OpenBulletSettings`, `GeneralSettings`, `ConfigSection`, `JobDisplayMode` |
| Opcje katalogu danych | 1 | `UserDataSettingsOptions` |
| Lokalny kanał aktualizacji | 1 | `UpdateChannel` |
| Model bazowy i identyfikatory JDBC | 1 | `Entity` |
| Częściowe mapowanie administracyjne tabeli Guests | 1 | `GuestEntity` |
| Wymaga osobnego przeglądu ochrony danych | 1 | `SecuritySettings` |
| Zachowanie w lokalnym JSON bez interpretacji | 3 | `CustomSnippet`, `RemoteSettings`, `RemoteConfigsEndpoint` |
| Poza zakresem migracji administracyjnej | 40 | Data (7), Hits (8), Jobs (6), Proxies wraz z Sources (11), Sharing (1), `ProxyCheckTarget` i sześć pozostałych encji |

Ostatnia grupa obejmuje modele automatyzacji, testowania poświadczeń, obsługi proxy i udostępniania. Spis rejestruje ich obecność w źródłach. Nie planujemy przenoszenia tych mechanizmów.

## Zależności i kolejność prac

[Mapa modułów i hostów](POSTEP.md#mapa-zależności) pokazuje zależności Maven, połączenia usług i odwołania projektów C#. [Test wyboru bazy](POSTEP.md#wybór-bazy-dla-podpisanych-kopii) obejmuje rozdzielone ścieżki Web.

### 1. Katalog danych i wybór bazy

[`UserDataSettingsOptions`](../../OpenBullet2.Core/Options/UserDataSettingsOptions.cs) dostarcza `Settings.UserDataFolder`. [UserDataDirectoryProvider](../../OpenBullet2.Core/Services/UserDataDirectoryProvider.cs) pobiera opcje przez `IOptions<T>`, zastępuje brak, pusty tekst lub same białe znaki wartością `UserData` i łączy segmenty przez `Path.Combine`. W Javie host przekazuje wartość po uwzględnieniu własnych źródeł konfiguracji. [UserDataSettingsOptions](../../java/openbullet-settings/src/main/java/org/openbullet/settings/UserDataSettingsOptions.java) stosuje reguły białych znaków .NET. [UserDataDirectoryProvider](../../java/openbullet-settings/src/main/java/org/openbullet/settings/UserDataDirectoryProvider.java) rozwiązuje ścieżki względem wskazanego katalogu roboczego.

| Konsument | Skąd bierze ścieżkę SQLite |
|---|---|
| [Native](../../OpenBullet2.Native/App.xaml.cs#L57) | Przy starcie ustawia `DefaultConnection` na `OpenBullet.db` pod katalogiem danych. |
| [Web](../../OpenBullet2.Web/Program.cs#L117) | Czyta `ConnectionStrings:DefaultConnection` niezależnie od [opcji katalogu](../../OpenBullet2.Web/Program.cs#L44). |
| [Fabryka EF](../../OpenBullet2.Core/ApplicationDbContextFactory.cs) | Przy projektowaniu schematu używa stałej ścieżki `UserData/OpenBullet.db`. |
| [Podpisana sesja w Javie](MODELE.md#podpisana-sesja-kopii) | `Prepared.createBackup` używa bazy wybranej przez konfigurację Native lub Web. Wariant `BackupSession.create(source, …)` zakłada wspólny katalog. |

Przykład dla hosta z niestandardowym katalogiem danych i domyślną konfiguracją Web

```java
var paths = new UserDataDirectoryProvider(workDir, new UserDataSettingsOptions("Dane Łódź"));
Path logs = paths.getPath("Logs");
Path desktop = paths.nativeDatabase(); // Dane Łódź/OpenBullet.db
Path web = paths.webDatabase("Data Source=UserData/OpenBullet.db;");
```

Metody operują na ścieżkach systemu hosta bez odczytu plików, tworzenia katalogów i otwierania SQLite. Do `getPath` przekazujemy zaufane segmenty, ponieważ ścieżka bezwzględna zastępuje wcześniejsze segmenty. `webDatabase` obsługuje pojedyncze `Data Source` bez cudzysłowów, z opcjonalnym końcowym średnikiem. Brak wartości, dodatkowe parametry, URI SQLite i baza w pamięci powodują błąd bez wypisywania konfiguracji.

[Test dwóch plików](../../java/openbullet-settings/src/test/java/org/openbullet/settings/UserDataDirectoryProviderTest.java) sprawdza wybór lokalizacji i zachowanie zawartości obu plików. [Testy podpisanych sesji](../../java/openbullet-migration/src/test/java/org/openbullet/migration/MigrationRehearsalTest.java) porównują dane odczytane przez diagnostykę z próbą odtworzenia archiwum.

### 2. Ustawienia i ich konsumenci

[OpenBulletSettingsService](../../OpenBullet2.Core/Services/OpenBulletSettingsService.cs) korzysta z katalogu danych i Newtonsoft.Json. W C# obsługuje również tworzenie domyślnego pliku i zapis. [SettingsMigration](../../java/openbullet-settings/src/main/java/org/openbullet/settings/SettingsMigration.java) używa Gson i jawnego wyboru pól. Zachować ten sposób odczytu bez tworzenia klas na podstawie metadanych JSON. Szczegóły kontraktów zawiera [plan modeli](MODELE.md).

`OpenBulletSettings` łączy cztery sekcje.

| Sekcja | Zależności i zakres obsługi |
|---|---|
| `CustomizationSettings` | [Model Javy](../../java/openbullet-settings/src/main/java/org/openbullet/settings/CustomizationSettings.java) obejmuje 24 właściwości lokalne. Widoki Web udostępniają tylko wybrane pola. |
| `GeneralSettings` | Z 16 właściwości cztery trafiają do lokalnych preferencji (`Culture`, `WarnConfigNotSaved`, `WarnDangerousConfig`, `UpdateChannel`). Widok Web korzysta z `ConfigSectionOnLoad` (`ConfigSection`), `DefaultJobDisplayMode` (`JobDisplayMode`) i `JobManagerUpdateInterval`. Pozostałe dziewięć zachowujemy lokalnie, w tym listę `CustomSnippet`. |
| `RemoteSettings` | Lista `RemoteConfigsEndpoint` zawiera adresy i klucze API. Zachować lokalnie bez publikacji i bez połączeń sieciowych. `Sharing.Endpoint` jest odrębnym typem. |
| `SecuritySettings` | Dziewięć pól, w tym sekrety. Kod C# używa generatora kryptograficznego i BCrypt.Net. Wykluczyć wartości z logów i widoków Web. |

[UpdateChannel](../../java/openbullet-settings/src/main/java/org/openbullet/settings/UpdateChannel.java) odwzorowuje lokalną preferencję kanału aktualizacji. [Testy](../../java/openbullet-settings/src/test/java/org/openbullet/settings/UpdateChannelTest.java) obejmują wartości Core, nieznane kody, widoki Web oraz zgodność starszych kopii.

[OpenBulletSettingsService w Javie](../../java/openbullet-settings/src/main/java/org/openbullet/settings/OpenBulletSettingsService.java) przyjmuje `UserDataDirectoryProvider`. Odczyt i walidację modelu interfejsu wykonuje `SettingsMigration`, a zapis i przywracanie czterech lokalnych preferencji obsługuje `LocalPreferencesStore`. `CustomizationStore` zapisuje cztery pola wyglądu i przechowuje ich osobną kopię. `ThemeStore` korzysta z podkatalogu `Themes` w tym samym katalogu danych. [Przykład użycia](README.md#wspólna-usługa-ustawień) pokazuje wybór katalogu i ponowny odczyt po zmianie.

### 3. Granica warstwy danych

[Entity](../../OpenBullet2.Core/Entities/Entity.cs) definiuje całkowite `Id`. [ApplicationDbContext](../../OpenBullet2.Core/ApplicationDbContext.cs) udostępnia siedem zbiorów encji. [Repozytoria](../../OpenBullet2.Core/Repositories) zależą od modelu encji, a implementacje bazodanowe od EF Core. [openbullet-database](../../java/openbullet-database) obsługuje kopie SQLite i weryfikację schematu. Java obsługuje model bazowy, jego klucz i wspólną warstwę repozytoriów. Pierwsze konkretne repozytorium obsługuje tabelę `Guests`.

[Entity w Javie](../../java/openbullet-database/src/main/java/org/openbullet/database/Entity.java) zachowuje mutowalny `int` i domyślne `0` z C#. `getId()` i `setId(int)` obsługują cały zakres od −2147483648 do 2147483647. Dwa różne obiekty o tym samym kluczu zachowują odrębną tożsamość. Nadanie klucza po utworzeniu obiektu nie zmienia jego pozycji w kolekcji opartej na haszowaniu.

[Model EF Core](../../OpenBullet2.Core/Migrations/ApplicationDbContextModelSnapshot.cs) oznacza siedem kluczy `Id` jako generowane przy dodaniu. W SQLite jawne wstawienie zera zapisuje zero. Aby baza wygenerowała klucz, należy pominąć kolumnę `Id` przy wstawianiu i odczytać wynik `RETURNING Id`. Samo zero w obiekcie nie rozstrzyga, czy rekord już istnieje.

[EntityIds](../../java/openbullet-database/src/main/java/org/openbullet/database/EntityIds.java) obsługuje indeksy JDBC liczone od 1. Konwersja korzysta z typów zwracanych przez sterownik Xerial.

| Operacja | Kontrakt |
|---|---|
| `read` | Wymaga liczby całkowitej typu SQLite INTEGER w zakresie Int32. SQL NULL powoduje `SQLDataException` ze stanem `22004`. |
| `readNullable` | Dopuszcza także SQL NULL i zwraca wtedy `null`, np. dla brakującego wiersza w złączeniu zewnętrznym. |
| Obie metody odczytu | Przekroczenie zakresu daje stan `22003`. TEXT, REAL i BLOB dają `22005`, nawet gdy wartość wygląda jak liczba. |
| `bind` i `bindNullable` | Wiążą parametr przez `setInt`. Druga metoda obsługuje również `null` przez `setNull` z typem INTEGER. |

[Testy modelu](../../java/openbullet-database/src/test/java/org/openbullet/database/EntityTest.java) korzystają z SQLite w pamięci. [Test zgodności EF](../../java/openbullet-migration/src/test/java/org/openbullet/migration/EmptyCoreTest.java) sprawdza metadane kluczy na pustej bazie referencyjnej i pomija tabele techniczne EF.

### Repozytoria JDBC

[Interfejs IRepository](../../java/openbullet-database/src/main/java/org/openbullet/database/IRepository.java) i [klasa bazowa DbRepository](../../java/openbullet-database/src/main/java/org/openbullet/database/DbRepository.java) przenoszą wspólne operacje [kontraktu Core](../../OpenBullet2.Core/Repositories/IRepository.cs) i [implementacji EF](../../OpenBullet2.Core/Repositories/DbRepository.cs) na synchroniczny JDBC. Repozytorium korzysta z istniejącej tabeli z kluczem `Id INTEGER PRIMARY KEY`. Operacje zwracają obiekty niezależne od połączenia. Zmiany w obiekcie wymagają jawnego zapisu.

| C# | Java | Zachowanie |
|---|---|---|
| `AddAsync` | `add`, `addAll` | Dla nowego obiektu z `Id=0` SQLite generuje klucz. Wstawienie wiąże SQL NULL w kolumnie klucza. Odczyt `RETURNING Id` sprawdza zakres Int32. Obiekty otrzymują nowe klucze po zatwierdzeniu całej partii. Pozostałe identyfikatory są jawne. |
| `GetAsync` | `get` | Brak rekordu daje `Optional.empty()`. |
| `GetAll` | `getAll` | Wczytuje wszystkie wiersze według rosnącego Id do listy o niemodyfikowalnej strukturze. Brakuje odroczonych zapytań i filtrowania `IQueryable`. |
| `UpdateAsync` | `update`, `updateAll` | Aktualizuje wskazany klucz, również zero. Brak rekordu powoduje wyjątek ze stanem SQL `02000`. Aby dodać nowy obiekt, użyj `add`. |
| `DeleteAsync` | `delete`, `deleteAll` | Usuwa według klucza. Brak rekordu wycofuje całą partię. |
| `Attach` | `attach` | Zwraca niezerowy klucz powiązanego obiektu do przypisania w polu relacji. JDBC nie śledzi grafu obiektów. SQLite sprawdza istnienie rekordu przy zapisie, jeśli schemat definiuje klucz obcy. |

Klasa pochodna podaje w konstruktorze nazwę tabeli i uporządkowaną listę kolumn poza `Id`. Nazwy pochodzą ze stałego mapowania aplikacji. `readFields` tworzy nowy obiekt, a `bindFields` wiąże parametry w tej samej kolejności od indeksu 1. Repozytorium obsługuje klucz osobno. [Testy z tabelą notes](../../java/openbullet-database/src/test/java/org/openbullet/database/DbRepositoryTest.java) zawierają kompletne przykładowe mapowanie.

Zapisy tej samej instancji są serializowane. Jedna niepusta partia korzysta z jednej transakcji i jednej instrukcji parametryzowanej. Osobne wywołania mają niezależne transakcje. Podczas operacji nie modyfikuj przekazanych obiektów z innych wątków. Przerwanie wątku jest sprawdzane przed operacją, między wierszami i przed zakończeniem partii zapisu. Wykryte przerwanie powoduje `CancellationException` i wycofanie rozpoczętej partii. Trwające wywołanie sterownika może zakończyć się przed wykryciem przerwania.

### Repozytorium gości

[GuestEntity](../../java/openbullet-database/src/main/java/org/openbullet/database/GuestEntity.java) dziedziczy po `Entity`. [IGuestRepository](../../java/openbullet-database/src/main/java/org/openbullet/database/IGuestRepository.java) specjalizuje `IRepository<GuestEntity>`, a [DbGuestRepository](../../java/openbullet-database/src/main/java/org/openbullet/database/DbGuestRepository.java) korzysta ze wspólnych operacji na pojedynczych encjach i partiach. Podobnie jak [interfejs Core](../../OpenBullet2.Core/Repositories/IGuestRepository.cs), kontrakt nie dodaje własnych metod wyszukiwania.

| Kolumna Guests | Kontrakt Javy |
|---|---|
| `Id` | Klucz Int32 dziedziczony z `Entity`. |
| `Username` | Tekst opcjonalny. Pusty ciąg pozostaje odrębny od NULL. |
| `AccessExpiration` | Wymagany `LocalDateTime` z precyzją 100 ns. Domyślna wartość odpowiada `DateTime.MinValue`. |
| `PasswordHash`, `AllowedAddresses` | Opcjonalne pola tekstowe dostępne wewnątrz pakietu, tylko do odczytu z bazy. Przy dodawaniu w schemacie Core otrzymują NULL. Aktualizacja zachowuje ich bieżące wartości w SQLite. |

`DbRepository` może przyjąć osobną listę kolumn tylko do odczytu. W wyniku zapytania występują one po polach zapisywalnych, przed identyfikatorem. Instrukcje INSERT i UPDATE pomijają je również przy edycji obiektu utworzonego poza repozytorium. Usunięcie rekordu usuwa cały wiersz i podlega ograniczeniom relacji w bazie.

Do widoku administracyjnego przekazuj wyłącznie `GuestEntity.Summary`. Metoda `summary()` tworzy niezależny widok z identyfikatorem, nazwą użytkownika i terminem wygaśnięcia. Pełna encja zawiera dane poufne. Nie zapisuj jej w logach ani nie udostępniaj przez API. Repozytorium nie wykonuje uwierzytelniania i nie ładuje kolekcji `ProxyGroups`.

[Testy JDBC](../../java/openbullet-database/src/test/java/org/openbullet/database/DbGuestRepositoryTest.java) obejmują wartości domyślne, zachowanie poufnych kolumn, pusty tekst, NULL, precyzję czasu i wycofanie partii. [Test zgodności EF](../../java/openbullet-migration/src/test/java/org/openbullet/migration/EmptyCoreTest.java) dodaje, odczytuje, aktualizuje i usuwa syntetyczny rekord na osobnej kopii pustej bazy po migracjach Core.

#### Integralność danych po usunięciu gościa

[Model EF Core](../../OpenBullet2.Core/ApplicationDbContext.cs) przewiduje zachowanie zależnych wierszy po usunięciu gościa. SQLite ustawia ich `OwnerId` na NULL. Jest to utrata powiązania z właścicielem, więc po usunięciu konta nie można na tej podstawie wywnioskować, że usunięto również jego dane.

[Test integralności](../../java/openbullet-migration/src/test/java/org/openbullet/migration/EmptyCoreTest.java) działa na oddzielnych kopiach bazy referencyjnej i czterech baz po wznowieniu migracji EF Core. Sprawdza, czy błąd drugiego usunięcia w partii przywraca pierwszy rekord i wszystkie jego powiązania. Po udanym usunięciu sprawdza zachowanie wierszy, relacji innego gościa oraz wcześniejszego NULL. Oba etapy kończy kontrola `foreign_key_check`.

Zakres obejmuje zachowanie bazy wobec zmian w `GuestEntity`. Test wykorzystuje puste rekordy syntetyczne. Nie wprowadza do Javy `ProxyGroupEntity`, `IProxyGroupRepository`, `DbProxyGroupRepository` ani nawigacji z konta gościa.

### Repozytoria tylko do odczytu

[GuestSummaryRepository](../../java/openbullet-database/src/main/java/org/openbullet/database/GuestSummaryRepository.java) pobiera wyłącznie `Id`, `Username` i `AccessExpiration`. Do odczytu listy administracyjnej użyj `getAll()`, a do odczytu jednego wpisu `get(id)`. Obie metody tworzą `GuestEntity.Summary` bez wczytywania pełnych encji. [Test widoku](../../java/openbullet-database/src/test/java/org/openbullet/database/GuestSummaryRepositoryTest.java) korzysta z tabeli pozbawionej poufnych kolumn.

[CoreIntegrityRepository](../../java/openbullet-database/src/main/java/org/openbullet/database/CoreIntegrityRepository.java) kontroluje klucze w kopii bazy przy użyciu jednego połączenia tylko do odczytu. Wzorzec schematu pobierz z osobnej zaufanej bazy tej samej wersji.

```java
var expected = DatabaseBackup.inspectSchema(reference);
var audit = new CoreIntegrityRepository(new SqliteDatabase(copy));
var report = audit.inspect(expected);
```

Niezgodność schematu przerywa kontrolę wyjątkiem SQL. Po pomyślnym porównaniu raport podaje liczbę sprawdzonych tabel, liczbę kluczy głównych spoza kontraktu Int32 oraz liczbę naruszeń kluczy obcych w całej bazie. Kontrola identyfikatorów obejmuje siedem tabel encji Core. Raport nie zawiera treści rekordów. Wynik `valid()` dotyczy tych kontroli. Pełna weryfikacja kopii wymaga także sprawdzenia sumy kontrolnej i integralności pliku przez `DatabaseBackup.verify`.

[Testy EF Core](../../java/openbullet-migration/src/test/java/org/openbullet/migration/EmptyCoreTest.java) porównują pliki przed odczytem i po nim dla bazy referencyjnej i czterech wznowionych migracji. Osobna próba obejmuje zmianę schematu, przekroczenie obu granic Int32 oraz osierocony klucz obcy. Operacyjna obsługa pozostałych sześciu encji pozostaje poza zakresem administracyjnym.

### Usługa administracyjna

[AdministrativeService](../../java/openbullet-database/src/main/java/org/openbullet/database/AdministrativeService.java) łączy `CoreIntegrityRepository` i `GuestSummaryRepository`. Metoda `load()` porównuje schemat ze wzorcem, kontroluje klucze i pobiera widok gości w jednej transakcji tylko do odczytu. Zmiany zatwierdzone po pierwszym odczycie przez inne połączenie będą widoczne dopiero przy kolejnym `load()`.

```java
var expected = DatabaseBackup.inspectSchema(reference);
var admin = new AdministrativeService(new SqliteDatabase(copy), expected);
var snapshot = admin.load();
var report = snapshot.integrity();
if (report.valid()) {
    List<GuestEntity.Summary> guests = snapshot.guests();
    Optional<GuestEntity.Summary> guest = snapshot.guest(id);
}
```

Wzorzec pochodzi z oddzielnej, zaufanej bazy. Lista jest niemodyfikowalna i uporządkowana według Id. `guest(id)` przeszukuje już pobraną listę w pamięci. Wynik zawiera tylko identyfikator, nazwę i termin wygaśnięcia. Wywołujący odpowiada za uprawnienia do odczytu tych danych.

| Wynik kontroli | Zachowanie |
|---|---|
| Poprawne klucze | Raport i lista gości z tego samego stanu bazy. Lista może być pusta. |
| Id poza zakresem lub naruszenie klucza obcego | Raport z licznikami naruszeń. Usługa pomija zapytanie o gości, więc przed interpretacją pustej listy sprawdź `report.valid()`. |
| Niezgodny schemat albo błąd odczytu pola, np. daty | Metoda zgłasza `SQLException` bez zwracania częściowych danych. |

[Testy usługi](../../java/openbullet-database/src/test/java/org/openbullet/database/AdministrativeServiceTest.java) obejmują zmianę zatwierdzoną przez drugie połączenie w trybie WAL między kontrolą kluczy a odczytem listy. [Testy zgodności EF](../../java/openbullet-migration/src/test/java/org/openbullet/migration/EmptyCoreTest.java) sprawdzają bazę referencyjną, cztery wznowione migracje i przykładowe konto.

### Konfiguracja startowa

[ApplicationBootstrap](../../java/openbullet-migration/src/main/java/org/openbullet/migration/ApplicationBootstrap.java) inicjuje lokalną usługę tylko do odczytu. Host wskazuje katalog bazowy z `appsettings.json` i schemat z niezależnej, zaufanej bazy tej samej wersji. Przykład wymaga obsługi `IOException`, `SQLException` oraz błędów konfiguracji `IllegalArgumentException`.

```java
var expected = DatabaseBackup.inspectSchema(reference);
var started = ApplicationBootstrap.start(ApplicationBootstrap.Host.NATIVE, baseDir, expected);
var initial = started.initial();
var current = started.service().load();
```

Dla Web wybierz `ApplicationBootstrap.Host.WEB`. Trzeci argument jest wzorcem schematu. Opcjonalny czwarty argument typu `Map<String, String>` zastępuje środowisko procesu, np. `Map.of()` wyłącza nadpisania. Zmienne środowiskowe mają pierwszeństwo przed poprawnie odczytanymi wartościami pliku.

| Ustawienie JSON | Zmienna środowiskowa | Zastosowanie |
|---|---|---|
| `Settings.UserDataFolder` | `Settings__UserDataFolder` | Oba warianty. Brak, null, pusta wartość i same białe znaki oznaczają `UserData`. Ścieżki względne są liczone od `baseDir`. |
| `ConnectionStrings.DefaultConnection` | `ConnectionStrings__DefaultConnection` | Web wymaga pojedynczego `Data Source=ścieżka;`. Native zawsze wyznacza bazę jako `OpenBullet.db` w katalogu danych. |
| `Logging.LogLevel.Default` | `Logging__LogLevel__Default` | Minimalny poziom zdarzeń aplikacji. Domyślnie `Information`. |
| `Serilog.MinimumLevel.Default` | `Serilog__MinimumLevel__Default` | Alternatywny klucz poziomu w konfiguracjach .NET. |

Native wymaga pliku. Web może korzystać wyłącznie ze środowiska. Parser Gson czyta ścisły JSON w UTF-8. Obsługuje zagnieżdżone obiekty i płaskie klucze z dwukropkiem. Nazwy są porównywane bez rozróżniania wielkości liter. Zduplikowane ustawienia w jednym źródle i błędne typy powodują błąd. Komentarze i końcowe przecinki są niedozwolone. Pozostałe wartości, w tym konfiguracja serwera i miejsc zapisu Serilog, nie sterują tą usługą.

`start` wykonuje pierwszy odczyt przed zwróceniem obiektu `Started`. Brak bazy, niezgodny schemat lub uszkodzony JSON przerywa start. Naruszenia kluczy pozostawiają dostęp do raportu bez listy gości. Sprawdź `initial.administration().integrity().valid()`. Brak `OpenBulletSettings.json` oznacza domyślne ustawienia w pamięci. Usługa nie zakłada katalogów, nie uruchamia serwera ani nie zmienia katalogu roboczego JVM.

`service().load()` odświeża dane lokalne i SQLite. Zmiana konfiguracji startowej wymaga ponownego `start`. [Testy](../../java/openbullet-migration/src/test/java/org/openbullet/migration/ApplicationServiceTest.java) obejmują oba pliki aplikacji z repozytorium, nadpisania, błędne dane i brak bazy.

### Logowanie i diagnostyka

[ApplicationDiagnostics](../../java/openbullet-migration/src/main/java/org/openbullet/migration/ApplicationDiagnostics.java) obsługuje uruchomienie lokalnej usługi i kolejne odczyty. Środowisko ma pierwszeństwo przed plikiem. W tym samym źródle wygrywa `Logging:LogLevel:Default`. Obsługiwane poziomy to `Trace`, `Debug`, `Information`, `Warning`, `Error`, `Critical` i `None`. Nazwy `Verbose` i `Fatal` odpowiadają `Trace` i `Critical`. Wielkość liter nie ma znaczenia. `None` wyłącza zdarzenia po wczytaniu poprawnego poziomu. Wcześniejsze awarie konfiguracji są raportowane przy domyślnym progu.

Domyślnym odbiorcą jest `System.Logger` o nazwie `org.openbullet.migration`. Filtry loggera JVM mogą dodatkowo ograniczyć widoczność komunikatów, w szczególności `Debug`. Usługa nie zmienia ustawień całej JVM ani nie tworzy plików. Własny odbiorca `Consumer<ApplicationDiagnostics.Event>` może przekazać zdarzenia do systemu logowania hosta.

```java
var started = ApplicationBootstrap.start(ApplicationBootstrap.Host.NATIVE, baseDir, expected,
        System.getenv(), event -> System.err.println(event));
```

| Etap | Zdarzenia |
|---|---|
| `CONFIGURATION` | `CONFIGURED` po walidacji konfiguracji i utworzeniu usług. |
| `SETTINGS` | `SETTINGS_LOADED` po odczycie lokalnych ustawień. |
| `DATABASE` | `CHECKS_PASSED` po kontroli kluczy lub ostrzeżenie `INTEGRITY_VIOLATIONS` bez danych gości. |
| `STARTUP` | `READY` tylko po poprawnym pierwszym odczycie i pozytywnej kontroli integralności. |

Udane etapy pośrednie mają poziom `Debug`, a gotowość `Information`. Kategorie błędów obejmują brak pliku, odmowę dostępu, błąd wejścia lub wyjścia, niewłaściwe dane i błąd bazy z klasyfikacją SQLite. Nieoczekiwany wyjątek wykonania otrzymuje poziom `Critical`. Wyjątki są ponownie zgłaszane bez zmiany typu. Zdarzenie zawiera wyłącznie wartości wyliczeniowe i opcjonalną kategorię SQLite. Oryginalny wyjątek może zawierać ścieżki lub inne poufne dane, więc nie publikuj jego treści. Wyjątek `RuntimeException` odbiorcy nie przerywa operacji.

[Testy diagnostyki](../../java/openbullet-migration/src/test/java/org/openbullet/migration/ApplicationServiceTest.java) sprawdzają kolejność zdarzeń, nadpisania środowiskowe, brak danych prywatnych, błędy pierwszego i kolejnych odczytów oraz awarię odbiorcy.

### Ustawienia Web i Desktop bez SQLite

[UiSettingsReader](../../java/openbullet-settings/src/main/java/org/openbullet/settings/UiSettingsReader.java) z modułu `openbullet-settings` czyta lokalny dokument bez połączenia JDBC, schematu i listy gości. Jeśli host już wybrał katalog danych, wystarczy `new UiSettingsReader(directories)`. Wariant z konfiguracją startową korzysta z [ApplicationBootstrap](../../java/openbullet-migration/src/main/java/org/openbullet/migration/ApplicationBootstrap.java).

```java
var reader = ApplicationBootstrap.settings(ApplicationBootstrap.Host.WEB, baseDirectory);
var ui = reader.load();
String limited = ui.limitedWebJson();
String appearance = ui.customizationWebJson();
var selection = reader.themeSelection(ui);
```

Dla Desktop użyj `Host.NATIVE`. W obu wariantach `settings` odczytuje tylko `Settings:UserDataFolder` i jego nadpisanie środowiskowe. Trzeci argument pozwala podać własną mapę środowiska. Native nadal wymaga `appsettings.json`, dla Web plik jest opcjonalny. Nie trzeba podawać `DefaultConnection`. Błędna składnia JSON lub niewłaściwy typ ścieżki katalogu przerywa operację. Zmiana katalogu wymaga utworzenia nowego czytnika.

Każde `load()` zwraca nowy, niemutowalny [UiSettings](../../java/openbullet-settings/src/main/java/org/openbullet/settings/UiSettings.java). Brak pliku ustawień daje wartości domyślne bez tworzenia katalogów. Uszkodzony dokument powoduje błąd. Odczyt nie przechowuje pełnego dokumentu w wyniku.

- Desktop ma dostęp do `preferences()` oraz `desktop()`. Model wyglądu zawiera 18 kolorów pod nazwami pól Core, ścieżkę i krycie tła, nazwę motywu, motyw edytora i dwie flagi. Czytnik nie otwiera pliku obrazu.
- Web otrzymuje wyłącznie odpowiedni [widok JSON](MODELE.md#test-zgodności-widoków-json). Host decyduje o uprawnieniach. Nie serializuj modelu Desktop ani danych lokalnych do odpowiedzi HTTP.
- `themeSelection(ui)` sprawdza aktualny katalog CSS dla nazwy z przekazanego odczytu. Zwraca `PRESENT`, `MISSING`, `CASE_MISMATCH` lub `UNSET`. Brak katalogu motywów daje `MISSING` dla poprawnej niepustej nazwy. Nieprawidłowa nazwa lub błąd dostępu do katalogu powodują wyjątek. Samo `load()` nie wymaga motywu.

[Próby bez SQLite](../../java/openbullet-settings/src/test/java/org/openbullet/settings/UiSettingsReaderTest.java) obejmują wartości domyślne, odświeżanie i prywatność danych. Pełne `start`, `diagnose` i `report` nadal sprawdzają bazę.

### Dostępność HTTP

[HealthHandler](../../java/openbullet-web-settings/src/main/java/org/openbullet/web/settings/HealthHandler.java) przenosi [HealthCheck](../../OpenBullet2.Web/Controllers/HealthController.cs) pod adresem z [przykładu Web](../../OpenBullet2.Web/OpenBullet2.Web.http). Aby włączyć kontrolę, host rejestruje ją osobno.

```java
server.createContext(HealthHandler.PATH, new HealthHandler());
```

`GET /api/v1/health` zwraca pustą odpowiedź 200 z `Cache-Control: no-store`. Kontrola potwierdza, że działa obsługa żądań. Nie otwiera plików, nie łączy się z bazą i nie ujawnia wersji ani danych hosta. Działa bez tokenu. Inne metody otrzymują 405 z `Allow: GET`, a dodatkowe segmenty ścieżki 404. Osobny test sprawdza, że po poprawnej odpowiedzi z `/health` żądanie ustawień bez tokenu wciąż zwraca 401.

### Ograniczony odczyt ustawień przez HTTP

[SafeSettingsHandler](../../java/openbullet-web-settings/src/main/java/org/openbullet/web/settings/SafeSettingsHandler.java) implementuje `GET /api/v1/settings/safe`. Adres odpowiada [wywołaniu Angular](../../openbullet2-web-client/src/app/main/services/settings.service.ts) i [kontrolerowi C#](../../OpenBullet2.Web/Controllers/SettingsController.cs). [OpenAPI 3.1](../../java/openbullet-web-settings/src/main/resources/openapi.json) jest dołączone do JAR-a jako `/openapi.json`. Moduł używa `jdk.httpserver` oraz `openbullet-settings`. Nie uruchamia serwera przy załadowaniu.

Przykład rejestracji w istniejącym serwerze HTTPS. Host przekazuje `UserDataDirectoryProvider` i implementację `SafeSettingsHandler.AccessProvider` dla tego samego zakresu danych.

```java
var reader = new UiSettingsReader(directories);
var handler = new SafeSettingsHandler(reader, accessProvider);
server.createContext(SafeSettingsHandler.PATH, handler);
```

**Granica zaufania.** Host odpowiada za TLS, sprawdzenie autentyczności i ważności tokenu Bearer oraz aktualnego stanu konta przy każdym żądaniu. Dla JWT obejmuje to podpis, wystawcę, odbiorcę i okres ważności. Dostawca zwraca `Decision.ADMIN` wyłącznie dla zweryfikowanego administratora, a `Guest(expiresAt)` dla istniejącego gościa. Czas wygaśnięcia należy przeliczyć na `Instant` w strefie źródłowej. Zgodnie z [GuestFilter](../../OpenBullet2.Web/Auth/GuestFilter.cs) dostęp wygasa, gdy termin jest wcześniejszy niż bieżąca chwila. Przy oddzielnych katalogach użytkowników host musi powiązać tożsamość z właściwym czytnikiem. Żądanie nie wybiera katalogu.

| Wynik | Warunek |
|---|---|
| 200 | Administrator lub aktywny gość. Obie role otrzymują wyłącznie pięć pól `limitedWebJson()`. Brak dokumentu ustawień daje wartości domyślne. |
| 401 | Brak pojedynczego poprawnego nagłówka Bearer, `INVALID_TOKEN`, `INVALID_ROLE`, `UNKNOWN_GUEST` lub wygasłe konto. Odpowiedź zawiera `WWW-Authenticate: Bearer`. |
| 403 | Jawna odmowa polityki hosta przez `FORBIDDEN`. |
| 404 / 405 | Niedokładna ścieżka w kontekście lub metoda inna niż GET. |
| 500 / 503 | Błąd odczytu ustawień lub niedostępność dostawcy tożsamości. Błędy nie zawierają szczegółów wyjątku. |

[Próby HTTP](../../java/openbullet-web-settings/src/test/java/org/openbullet/web/settings/SafeSettingsHandlerTest.java) używają lokalnego serwera na losowym porcie i testowego dostawcy tożsamości. Sprawdzają obie role na [16 wzorcach](MODELE.md#test-zgodności-widoków-json), strukturę odpowiedzi OpenAPI, odmowę przed odczytem JSON i odświeżanie bez SQLite. Uruchom z katalogu `java` przez `./mvnw -B -pl openbullet-web-settings -am verify`. Przed wdrożeniem sprawdź integrację z docelowym dostawcą i TLS.

### Warstwa aplikacyjna Native i Web

[ApplicationService](../../java/openbullet-migration/src/main/java/org/openbullet/migration/ApplicationService.java) łączy `UiSettingsReader` i `AdministrativeService` w jednym lokalnym odczycie. Host przekazuje zaufane ścieżki przez `UserDataDirectoryProvider` i schemat z niezależnej bazy referencyjnej.

```java
var paths = new UserDataDirectoryProvider(workDir, new UserDataSettingsOptions("Dane Łódź"));
var expected = DatabaseBackup.inspectSchema(reference);
var desktop = ApplicationService.forNative(paths, expected);
var web = ApplicationService.forWeb(paths, "Data Source=Web/OpenBullet.db;", expected);
var snapshot = web.load();
var report = snapshot.administration().integrity();
if (report.valid()) {
    var guests = snapshot.administration().guests();
}
```

W przykładzie oba warianty odczytują `Dane Łódź/OpenBulletSettings.json`. Native korzysta z `Dane Łódź/OpenBullet.db`, a Web z `Web/OpenBullet.db` względem katalogu roboczego. Błędna konfiguracja Web lub brak wskazanej bazy przerywa operację. Usługa nie próbuje innej lokalizacji i nie tworzy brakującej bazy.

Każde `load()` odczytuje bieżące ustawienia i stan administracyjny. Brak pliku JSON oznacza domyślne wartości w pamięci. Uszkodzony JSON lub niezgodność schematu przerywa odczyt. Przy naruszeniu integralności kluczy wynik zawiera ustawienia i raport z pustą listą gości. Przed interpretacją listy sprawdź `report.valid()`.

`preferences()` i `theme()` służą do użytku lokalnego. Do klienta wysyłaj wyłącznie odpowiedni widok ustawień zwracany przez `limitedWebJson()` lub `customizationWebJson()`. Nie serializuj całego wyniku usługi do odpowiedzi HTTP. Za kontrolę dostępu do danych administracyjnych odpowiada host.

SQLite zapewnia spójny stan dla raportu i listy gości. Odczyt JSON odbywa się wcześniej, poza transakcją SQLite. Aby uzyskać wspólny punkt w czasie, wstrzymaj zapisy do obu źródeł. [Testy integracyjne](../../java/openbullet-migration/src/test/java/org/openbullet/migration/ApplicationServiceTest.java) obejmują dwa pliki o tej samej nazwie, odświeżanie obu źródeł i ochronę danych lokalnych.

### Połączenia i transakcje JDBC

[SqliteDatabase](../../java/openbullet-database/src/main/java/org/openbullet/database/SqliteDatabase.java) otwiera osobne połączenie na czas operacji i zamyka je także po błędzie. Konstruktor przyjmuje ścieżkę istniejącego pliku i opcjonalny czas oczekiwania na blokadę w milisekundach. Domyślna wartość wynosi 3000 ms. Zero wyłącza oczekiwanie. Limit dotyczy blokady SQLite, a nie całkowitego czasu wykonywania zapytania. Połączenie włącza klucze obce i ustawia `trusted_schema=OFF`.

- `read` otwiera bazę w trybie `ro`. Odczyt źródła kopii uwzględnia zatwierdzone strony WAL. Kolejne zapytania w tym trybie mogą widzieć różne wersje danych.
- `transaction` używa trybu `rw`, wyłącza automatyczne zatwierdzanie i wywołuje `commit` po pomyślnym zakończeniu funkcji. Brak pliku powoduje błąd otwarcia w obu trybach.
- Wewnętrzny `readImmutable` służy wyłącznie do sprawdzania samodzielnych, zamkniętych plików. [DatabaseBackup](../../java/openbullet-database/src/main/java/org/openbullet/database/DatabaseBackup.java) sprawdza obecność plików towarzyszących. [DatabaseMigration](../../java/openbullet-database/src/main/java/org/openbullet/database/DatabaseMigration.java) stosuje wszystkie kroki w jednej transakcji na kopii roboczej.

Przykład zakłada istniejącą tabelę testową `notes` z kolumnami `id` i `title`.

```java
var database = new SqliteDatabase(path);
int changed = database.transaction(db -> {
    try (var sql = db.prepareStatement("UPDATE notes SET title = ? WHERE id = ?")) {
        SqliteValues.bindText(sql, 1, title);
        EntityIds.bind(sql, 2, id);
        return sql.executeUpdate();
    }
});
```

Funkcja zamyka swoje instrukcje i wyniki. Zwraca dane niezależne od połączenia. Zarządzanie połączeniem, trybem automatycznego zatwierdzania i granicami transakcji należy do biblioteki. Aby wykonać kilka zmian atomowo, użyj tego samego przekazanego połączenia. Kolejne wywołanie `transaction` otworzy oddzielne połączenie.

Po błędzie SQL, wyjątku aplikacji lub błędzie zatwierdzenia biblioteka próbuje wycofać transakcję. Pierwotny wyjątek trafia do wywołującego. Dodatkowe błędy JDBC podczas wycofywania lub zamykania połączenia można odczytać przez `getSuppressed()`. Awaria zamykania po udanym zatwierdzeniu nie cofa zapisu. Biblioteka nie ponawia funkcji automatycznie.

`SqliteDatabase.classify(error)` rozpoznaje kody sterownika SQLite, w tym kody rozszerzone, i zwraca kategorie `BUSY`, `LOCKED`, `READ_ONLY`, `CONSTRAINT`, `CANNOT_OPEN`, `INVALID_DATABASE`, `IO` lub `FULL`. Wyjątki `SQLDataException` otrzymują kategorię `DATA`, pozostałe nierozpoznane błędy otrzymują `OTHER`. [Testy JDBC](../../java/openbullet-database/src/test/java/org/openbullet/database/SqliteDatabaseTest.java) obejmują blokadę zapisu, błąd odroczonego klucza obcego przy zatwierdzeniu i wcześniejsze wycofanie zmian przez sam silnik.

### Wartości skalarne SQLite

[SqliteValues](../../java/openbullet-database/src/main/java/org/openbullet/database/SqliteValues.java) odczytuje kolumny i wiąże parametry JDBC od indeksu 1. Metody `readNullable…` i `bindNullable…` zachowują SQL NULL jako `null` w Javie. Warianty wymagane odrzucają brak wartości ze stanem SQL `22004`. Dla wymaganego `bool` argumentem jest prymitywny `boolean`.

| C# | SQLite | Java | Metody dla wartości wymaganych |
|---|---|---|---|
| `DateTime` lub `DateTime?` | TEXT | `LocalDateTime` | `readDateTime`, `bindDateTime` |
| `bool` lub `bool?` | INTEGER 0 albo 1 | `boolean` lub `Boolean` | `readBoolean`, `bindBoolean` |
| `string` lub `string?` | TEXT | `String` | `readText`, `bindText` |

Cztery właściwości `DateTime` w modelu EF mają typ TEXT. Sterownik Microsoft.Data.Sqlite zapisuje datę i godzinę w formacie `yyyy-MM-dd HH:mm:ss` z opcjonalnym ułamkiem sekundy po kropce. Java przyjmuje od jednej do siedmiu cyfr ułamka i pomija końcowe zera przy zapisie. Zakres lat wynosi 0001–9999. Zapis spoza zakresu lub z dokładnością większą niż 100 ns kończy się błędem `22008`. Niepoprawny tekst daty, w tym przesunięcie strefy, daje `22007`.

SQLite nie zachowuje `DateTime.Kind`. Odczyt w .NET zwraca `Unspecified`. Java zachowuje godzinę zegarową bez konwersji strefy. Kontrakt nie obejmuje `DateTimeOffset` ani automatycznego przeliczania na UTC.

Dla wartości logicznych obowiązuje ścisły zapis używany przez sterownik .NET. Inne liczby całkowite dają `22003`. Niezgodna klasa wartości SQLite, np. tekst `"1"` zamiast liczby, daje `22005`. Pusty tekst i `false` pozostają odrębne od NULL. Walidacja dotyczy wartości zwracanej przez SQLite po zastosowaniu reguł typu kolumny.

[Testy JDBC](../../java/openbullet-database/src/test/java/org/openbullet/database/SqliteValuesTest.java) porównują zapis i odczyt z przykładami Microsoft.Data.Sqlite 10.0.7. W osobnej próbie na pięciu syntetycznych wierszach .NET 10 odczytał po ponownym zapisie przez Javę 27 identyczne liczby jednostek czasu (ticks), wartości logiczne, teksty i NULL. JVM używała strefy `Europe/Warsaw`.

## Spis deklaracji

Roslyn z SDK .NET 10.0.405 wykrył 49 klas i cztery wyliczenia. Linki prowadzą do deklaracji. Liczba właściwości obejmuje publiczne właściwości zadeklarowane bezpośrednio w typie. Przy wyliczeniach podano liczbę wartości w nawiasie. Ostatnia kolumna grupuje dyrektywy `using` całego pliku według pierwszego członu przestrzeni nazw. Nie uwzględnia odwołań kwalifikowanych, np. BCrypt.Net, ani typów z tej samej przestrzeni nazw.

[Projekt Core](../../OpenBullet2.Core/OpenBullet2.Core.csproj) odwołuje się bezpośrednio do [RuriLib](../../RuriLib/RuriLib.csproj), skąd uzyskuje również Newtonsoft.Json. Zależności pakietowe Core obejmują EF Core i SQLite, Microsoft.Extensions, BCrypt.Net-Core, MaxMind.GeoIP2 i ImageSharp.

| Typ | Katalog | Rodzaj | Właściwości | Importy pliku |
|---|---|---|---:|---|
| [`Entity`](../../OpenBullet2.Core/Entities/Entity.cs#L6) | Entities | klasa | 1 | — |
| [`GuestEntity`](../../OpenBullet2.Core/Entities/GuestEntity.cs#L9) | Entities | klasa | 5 | System |
| [`HitEntity`](../../OpenBullet2.Core/Entities/HitEntity.cs#L8) | Entities | klasa | 11 | System |
| [`JobEntity`](../../OpenBullet2.Core/Entities/JobEntity.cs#L10) | Entities | klasa | 5 | OpenBullet2, RuriLib, System |
| [`ProxyEntity`](../../OpenBullet2.Core/Entities/ProxyEntity.cs#L10) | Entities | klasa | 11 | RuriLib, System |
| [`ProxyGroupEntity`](../../OpenBullet2.Core/Entities/ProxyGroupEntity.cs#L8) | Entities | klasa | 3 | System |
| [`RecordEntity`](../../OpenBullet2.Core/Entities/RecordEntity.cs#L8) | Entities | klasa | 3 | — |
| [`WordlistEntity`](../../OpenBullet2.Core/Entities/WordlistEntity.cs#L6) | Entities | klasa | 6 | — |
| [`CombinationsDataPoolOptions`](../../OpenBullet2.Core/Models/Data/CombinationsDataPoolOptions.cs#L8) | Models/Data | klasa | 3 | RuriLib |
| [`DataPoolOptions`](../../OpenBullet2.Core/Models/Data/DataPoolOptions.cs#L8) | Models/Data | abstrakcyjna | 0 | RuriLib |
| [`FileDataPoolOptions`](../../OpenBullet2.Core/Models/Data/FileDataPoolOptions.cs#L9) | Models/Data | klasa | 2 | RuriLib, System |
| [`InfiniteDataPoolOptions`](../../OpenBullet2.Core/Models/Data/InfiniteDataPoolOptions.cs#L8) | Models/Data | klasa | 1 | RuriLib |
| [`RangeDataPoolOptions`](../../OpenBullet2.Core/Models/Data/RangeDataPoolOptions.cs#L8) | Models/Data | klasa | 5 | RuriLib |
| [`WordlistDataPoolOptions`](../../OpenBullet2.Core/Models/Data/WordlistDataPoolOptions.cs#L8) | Models/Data | klasa | 1 | RuriLib |
| [`WordlistFactory`](../../OpenBullet2.Core/Models/Data/WordlistFactory.cs#L13) | Models/Data | klasa | 0 | OpenBullet2, RuriLib, System |
| [`CustomWebhookHitOutputOptions`](../../OpenBullet2.Core/Models/Hits/CustomWebhookHitOutputOptions.cs#L8) | Models/Hits | klasa | 3 | RuriLib |
| [`DatabaseHitOutput`](../../OpenBullet2.Core/Models/Hits/DatabaseHitOutput.cs#L10) | Models/Hits | klasa | 0 | OpenBullet2, RuriLib, System |
| [`DatabaseHitOutputOptions`](../../OpenBullet2.Core/Models/Hits/DatabaseHitOutputOptions.cs#L6) | Models/Hits | klasa | 0 | — |
| [`DiscordWebhookHitOutputOptions`](../../OpenBullet2.Core/Models/Hits/DiscordWebhookHitOutputOptions.cs#L8) | Models/Hits | klasa | 4 | RuriLib |
| [`FileSystemHitOutputOptions`](../../OpenBullet2.Core/Models/Hits/FileSystemHitOutputOptions.cs#L8) | Models/Hits | klasa | 1 | RuriLib |
| [`HitOutputFactory`](../../OpenBullet2.Core/Models/Hits/HitOutputFactory.cs#L11) | Models/Hits | klasa | 0 | OpenBullet2, RuriLib, System |
| [`HitOutputOptions`](../../OpenBullet2.Core/Models/Hits/HitOutputOptions.cs#L8) | Models/Hits | abstrakcyjna | 0 | RuriLib |
| [`TelegramBotHitOutputOptions`](../../OpenBullet2.Core/Models/Hits/TelegramBotHitOutputOptions.cs#L8) | Models/Hits | klasa | 3 | RuriLib |
| [`JobOptions`](../../OpenBullet2.Core/Models/Jobs/JobOptions.cs#L9) | Models/Jobs | abstrakcyjna | 2 | RuriLib |
| [`JobOptionsFactory`](../../OpenBullet2.Core/Models/Jobs/JobOptionsFactory.cs#L13) | Models/Jobs | klasa | 0 | OpenBullet2, RuriLib, System |
| [`JobOptionsWrapper`](../../OpenBullet2.Core/Models/Jobs/JobOptionsWrapper.cs#L7) | Models/Jobs | klasa | 1 | — |
| [`JobType`](../../OpenBullet2.Core/Models/Jobs/JobType.cs#L6) | Models/Jobs | enum (5) | 0 | — |
| [`MultiRunJobOptions`](../../OpenBullet2.Core/Models/Jobs/MultiRunJobOptions.cs#L13) | Models/Jobs | klasa | 17 | OpenBullet2, RuriLib, System |
| [`ProxyCheckJobOptions`](../../OpenBullet2.Core/Models/Jobs/ProxyCheckJobOptions.cs#L10) | Models/Jobs | klasa | 7 | OpenBullet2, RuriLib |
| [`DBIPProxyGeolocationProvider`](../../OpenBullet2.Core/Models/Proxies/DBIPProxyGeolocationProvider.cs#L13) | Models/Proxies | klasa | 0 | MaxMind, RuriLib, System |
| [`DatabaseProxyCheckOutput`](../../OpenBullet2.Core/Models/Proxies/DatabaseProxyCheckOutput.cs#L15) | Models/Proxies | klasa | 0 | Microsoft, OpenBullet2, RuriLib, System |
| [`DatabaseProxyCheckOutputOptions`](../../OpenBullet2.Core/Models/Proxies/DatabaseProxyCheckOutputOptions.cs#L6) | Models/Proxies | klasa | 0 | — |
| [`FileProxySourceOptions`](../../OpenBullet2.Core/Models/Proxies/FileProxySourceOptions.cs#L9) | Models/Proxies | klasa | 2 | RuriLib |
| [`GroupProxySourceOptions`](../../OpenBullet2.Core/Models/Proxies/GroupProxySourceOptions.cs#L9) | Models/Proxies | klasa | 1 | OpenBullet2 |
| [`ProxyCheckOutputFactory`](../../OpenBullet2.Core/Models/Proxies/ProxyCheckOutputFactory.cs#L10) | Models/Proxies | klasa | 0 | Microsoft, RuriLib, System |
| [`ProxyCheckOutputOptions`](../../OpenBullet2.Core/Models/Proxies/ProxyCheckOutputOptions.cs#L8) | Models/Proxies | abstrakcyjna | 0 | RuriLib |
| [`ProxyFactory`](../../OpenBullet2.Core/Models/Proxies/ProxyFactory.cs#L9) | Models/Proxies | klasa | 0 | OpenBullet2, RuriLib |
| [`ProxySourceOptions`](../../OpenBullet2.Core/Models/Proxies/ProxySourceOptions.cs#L8) | Models/Proxies | abstrakcyjna | 0 | RuriLib |
| [`RemoteProxySourceOptions`](../../OpenBullet2.Core/Models/Proxies/RemoteProxySourceOptions.cs#L9) | Models/Proxies | klasa | 2 | RuriLib |
| [`GroupProxySource`](../../OpenBullet2.Core/Models/Proxies/Sources/GroupProxySource.cs#L14) | Models/Proxies/Sources | klasa | 1 | OpenBullet2, RuriLib, System |
| [`CustomizationSettings`](../../OpenBullet2.Core/Models/Settings/CustomizationSettings.cs#L6) | Models/Settings | klasa | 24 | — |
| [`ConfigSection`](../../OpenBullet2.Core/Models/Settings/GeneralSettings.cs#L8) | Models/Settings | enum (7) | 0 | System |
| [`JobDisplayMode`](../../OpenBullet2.Core/Models/Settings/GeneralSettings.cs#L22) | Models/Settings | enum (2) | 0 | System |
| [`UpdateChannel`](../../OpenBullet2.Core/Models/Settings/GeneralSettings.cs#L31) | Models/Settings | enum (3) | 0 | System |
| [`ProxyCheckTarget`](../../OpenBullet2.Core/Models/Settings/GeneralSettings.cs#L41) | Models/Settings | klasa | 2 | System |
| [`CustomSnippet`](../../OpenBullet2.Core/Models/Settings/GeneralSettings.cs#L60) | Models/Settings | klasa | 3 | System |
| [`GeneralSettings`](../../OpenBullet2.Core/Models/Settings/GeneralSettings.cs#L81) | Models/Settings | klasa | 16 | System |
| [`OpenBulletSettings`](../../OpenBullet2.Core/Models/Settings/OpenBulletSettings.cs#L6) | Models/Settings | klasa | 4 | — |
| [`RemoteConfigsEndpoint`](../../OpenBullet2.Core/Models/Settings/RemoteSettings.cs#L8) | Models/Settings | klasa | 2 | System |
| [`RemoteSettings`](../../OpenBullet2.Core/Models/Settings/RemoteSettings.cs#L24) | Models/Settings | klasa | 1 | System |
| [`SecuritySettings`](../../OpenBullet2.Core/Models/Settings/SecuritySettings.cs#L10) | Models/Settings | klasa | 9 | System |
| [`Endpoint`](../../OpenBullet2.Core/Models/Sharing/Endpoint.cs#L9) | Models/Sharing | klasa | 3 | System |
| [`UserDataSettingsOptions`](../../OpenBullet2.Core/Options/UserDataSettingsOptions.cs#L3) | Options | klasa | 1 | — |
