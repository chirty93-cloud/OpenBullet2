# Stan migracji i mapa zależności

Na gałęzi `migration/java-27-simulation` działa dziesięć modułów Java 27. Można uruchomić pulpit JavaFX, przeprowadzić lokalną diagnostykę, przygotować kopie i sprawdzić próbne odtworzenie danych. Web udostępnia dwa komponenty HTTP do osadzenia w serwerze. Pełne aplikacje WPF i ASP.NET Core nadal działają w C#.

**Testy Core.** Pulpit 0.1.18 dodaje [monitor E2E](DESKTOP.md#monitor-testów-e2e-core) w diagnostyce. Linux uruchamia procesy testowe w prywatnej przestrzeni montowań Bubblewrap. Przybył jeden plik produkcyjny Java i dwa testy JavaFX.

**Zmiany od pulpitu 0.1.11.** Wersja 0.1.12 dodaje [trendy i zestawienia](DESKTOP.md#trendy-i-zestawienia) z wyborem dat UTC. JavaFX i eksport korzystają ze wspólnego modelu `TrendChart`. Przybyły dwa pliki produkcyjne Java i cztery testy JUnit.

**Otwarte prace.** Do przełączenia klienta Web potrzeba integracji z hostem, HTTPS i rzeczywistym dostawcą tożsamości. W dystrybucji desktopowej pozostają próby podpisania wydania produkcyjnego i testy na fizycznych ekranach. Instalatory CI są artefaktami testowymi.

## Co już działa

| Moduł Maven | Pliki produkcyjne Java | Testy Linux | Dostępne funkcje i granice |
|---|---:|---:|---|
| [openbullet-reporting](../../java/openbullet-reporting/pom.xml) | 6 | 27 | Kontrola jakości danych. Wykresy, historia raportów, weryfikacja, rotacja, odzyskiwanie, model dokumentu, wyniki kontroli, eksport Markdown, HTML i PDF bez zależności od JDBC i JavaFX. |
| [openbullet-app-info](../../java/openbullet-app-info/pom.xml) | 3 | 11 | Historia zmian, porównania i eksport wydań, wersja kompilacji, licencja MIT i współtwórcy pobierani z zasobów JAR-a. |
| [rurilib-values](../../java/rurilib-values/pom.xml) | 21 | 257 | Konwersje, czas, kolekcje, kompresja i lokalne pliki. [Audyt API](API.md) klasyfikuje 143 metody C# w wybranym zakresie, w tym 128 z odpowiednikiem w Javie. |
| [openbullet-settings](../../java/openbullet-settings/pom.xml) | 18 | 199 | Preferencje, wygląd, motywy, kopie i dwa widoki JSON. Lokalny model wyglądu obejmuje 24 właściwości, zapis Web obejmuje cztery, a Desktop dwadzieścia. |
| [openbullet-database](../../java/openbullet-database/pom.xml) | 16 | 112 | JDBC, transakcje, kopie SQLite, odtwarzanie, kontrola schematu i kluczy, repozytoria administracyjne. Kontrola siedmiu tabel nie oznacza pełnego mapowania siedmiu encji. |
| [openbullet-migration](../../java/openbullet-migration/pom.xml) | 7 | 131 | Konfiguracja, lokalny odczyt danych, CLI, raporty, porównania, rotacja i odzyskiwanie historii. Osobno działają próby migracji i podpisane sesje kopii. |
| [openbullet-web-settings](../../java/openbullet-web-settings/pom.xml) | 2 | 30 | [Dostępność HTTP](CORE.md#dostępność-http). Odczyt ograniczonego widoku przez HTTP, kontrakt OpenAPI i kontrola dostępu. |
| [openbullet-desktop-settings](../../java/openbullet-desktop-settings/pom.xml) | 30 | 71 | [Scenariusze](DESKTOP.md#scenariusze), [Raporty](DESKTOP.md#raporty), [Historia zmian](DESKTOP.md#historia-zmian), [O programie](DESKTOP.md#o-programie), [Retencja kopii i rotacja kluczy](DESKTOP.md#miejsce-i-retencja), [Aktualizacje i odzyskiwanie](WYDANIA.md#aktualizacja-i-odzyskiwanie), [Instalatory MSI i DEB](DESKTOP.md#instalacja-bez-jdk), wspólne okno, [diagnostyka](DESKTOP.md#diagnostyka), preferencje ogólne, edytor kolorów, podgląd JavaFX, import i eksport palet CSS oraz [historia z wymianą archiwów, zmianą hasła i odzyskiwaniem](DESKTOP.md#przenoszenie-i-odzyskiwanie-historii). |
| [openbullet-simulation](../../java/openbullet-simulation/README.md) | 5 | 21 | Porównanie osi i statystyki równoczesnej dostępności. Syntetyczne odczyty stanu zabezpieczeń, czasy przerw i ocena kompletności pomiarów. |
| [openbullet-scenarios](../../java/openbullet-scenarios/README.md) | 5 | 20 | Kontrola całej biblioteki. Edycja osi czasu i biblioteka. Odczyt i walidacja JSON v1/v2, zapis nowego dokumentu v2. |
| **Razem** | **113** | **879** | **Dziesięć modułów Java 27** |

Liczby plików obejmują `src/main/java`. Wyniki testów pochodzą z pełnego `clean verify` z bazami EF Core. [CI](https://github.com/chirty93-cloud/OpenBullet2/actions/workflows/java-values.yml?query=branch%3Amigration%2Fjava-27-simulation) zakończyło się sukcesem na Ubuntu i Windows dla en-US/UTC oraz pl-PL/Europe/Warsaw. Na Windows dwa testy dowiązań symbolicznych są pomijane. Dwanaście testów awarii procesu wchodzi już w liczbę testów modułu raportowania.

[Inwentaryzacja Core](CORE.md#pokrycie-w-javie-27) obejmuje 53 typy. Dziewięć ma pełne lub częściowe odwzorowanie w zakresie opisanym w tabeli Core. Trzy są zachowywane w JSON bez interpretacji, jeden wymaga przeglądu ochrony danych, a 40 pozostaje poza zakresem administracyjnym. Nie ma wiarygodnego procentu ukończenia całej aplikacji. Inwentaryzacja Core nie obejmuje kosztu przeniesienia hostów, interfejsów ani dystrybucji.

## Mapa zależności

Strzałka prowadzi od konsumenta do bezpośredniej zależności. Pierwszy diagram pokazuje zależności produkcyjne [projektu Maven](../../java/pom.xml). Pomija testy, narzędzia budowania i zależności przechodnie.

```mermaid
flowchart LR
    M[openbullet-migration] --> S[openbullet-settings]
    M --> D[openbullet-database]
    M --> G[Gson]
    M --> A[openbullet-app-info]
    A --> J[java.base]
    A --> R[openbullet-reporting]
    M --> R
    UI --> R
    R --> G
    R --> PDF[Apache PDFBox i Liberation Sans]
    PDF --> JD[java.desktop]
    A --> CLog[CHANGELOG.md w JAR]
    W[openbullet-web-settings] --> S
    W --> JH[jdk.httpserver]
    UI[openbullet-desktop-settings] --> S
    UI --> D
    UI --> A
    UI --> BC[Bouncy Castle OpenPGP]
    UI --> FX[JavaFX Controls]
    UI --> G
    S --> G
    D --> X[Xerial SQLite JDBC]
    D --> T[Google Tink]
    V[rurilib-values] --> J
    SIM[openbullet-simulation] --> J
    UI -->|Scenarios i SimulationReports| SC[openbullet-scenarios]
    SC --> G
    SC --> SIM
    UI --> SIM
```

`rurilib-values` pozostaje samodzielny. Gson jest tam zależnością testową. [EmptyCore](../../java/tools/EmptyCore) wykorzystuje .NET i EF Core do przygotowania baz testowych. Uruchomienie lokalnego JAR-a wymaga Javy i sąsiedniego katalogu `lib`.

### Co można uruchomić niezależnie

| Funkcja | Wymaga | Może działać bez |
|---|---|---|
| Informacje o projekcie | [ApplicationInfo](../../java/openbullet-app-info/src/main/java/org/openbullet/info/ApplicationInfo.java) czyta wersję Maven oraz kopie [LICENSE](../../LICENSE) i [CONTRIBUTORS.md](../../CONTRIBUTORS.md) zbudowane razem z JAR-em. [ReleaseNotes](../../java/openbullet-app-info/src/main/java/org/openbullet/info/ReleaseNotes.java) udostępnia JavaFX i CLI wpisy z [CHANGELOG.md](../../CHANGELOG.md). | Sieci, SQLite i profilu |
| Dostępność HTTP | [HealthHandler](../../java/openbullet-web-settings/src/main/java/org/openbullet/web/settings/HealthHandler.java) i serwer JDK | Bazy, JSON, konta i weryfikacji tokenu |
| Odczyt ustawień Web | `SafeSettingsHandler`, dostawca tożsamości i `UiSettingsReader` | SQLite przy odczycie widoku |
| Diagnostyka integralności | Baza SQLite i zaufany wzorzec schematu | Serwera Web |
| Aktualizacja pulpitu | Metadane GitHub, podpisane pakiety obu wersji, zaufany klucz i instalator systemowy | Pythona i osobnego JDK |
| Odzyskiwanie aktualizacji | Lokalna kopia JVM, podpisane pakiety, dziennik i zaufany klucz | Dostępu do GitHub i działającego głównego programu |

### Połączenia między usługami

| Konsument | Zależności i odpowiedzialność |
|---|---|
| [AboutView](../../java/openbullet-desktop-settings/src/main/java/org/openbullet/desktop/AboutView.java) | Wspólnie z `AdminCli --version` i `--license` korzysta z `ApplicationInfo`. Pulpit uzupełnia dane o wersję instalatora i JVM. |
| [UpdateDialog](../../java/openbullet-desktop-settings/src/main/java/org/openbullet/desktop/UpdateDialog.java) | `UpdatePackages` sprawdza pakiety przez `ReleaseSignature`. `DesktopInstaller` przeprowadza instalację i powrót do poprzedniej wersji. `UpdateArchive`, `UpdateStorage` i `TrustedKeys` współdzielą blokadę zmian. |
| [AdminCli](../../java/openbullet-migration/src/main/java/org/openbullet/migration/AdminCli.java) | `config` korzysta z konfiguracji startowej. `diagnose` uruchamia odczyt aplikacji. `integrity` używa bezpośrednio wzorca schematu i pełnej kontroli SQLite. `report` łączy wyniki obu odczytów. |
| [ApplicationBootstrap](../../java/openbullet-migration/src/main/java/org/openbullet/migration/ApplicationBootstrap.java) | Wybiera ścieżki przez `UserDataDirectoryProvider` i przygotowuje `ApplicationDiagnostics`. [ApplicationService](../../java/openbullet-migration/src/main/java/org/openbullet/migration/ApplicationService.java) łączy `UiSettingsReader` z `AdministrativeService`. Sam czytnik ustawień działa również niezależnie w `openbullet-settings`. |
| [ReportHistory](../../java/openbullet-reporting/src/main/java/org/openbullet/reporting/ReportHistory.java) | Korzysta z plików JSON, blokady i sumy SHA-256. Weryfikacja archiwum działa bez otwierania SQLite. Wynik weryfikacji archiwum jest niezależny od stanu opisanej bazy. |
| [BackupSession](../../java/openbullet-migration/src/main/java/org/openbullet/migration/BackupSession.java) | Łączy `SettingsBackup`, `DatabaseBackup` i `ThemeBackup`. [VerifySession](../../java/openbullet-migration/src/main/java/org/openbullet/migration/VerifySession.java) sprawdza podpis i sumy. [MigrationRehearsal](../../java/openbullet-migration/src/main/java/org/openbullet/migration/MigrationRehearsal.java) sprawdza odtworzenie na kopiach roboczych. |

### Hosty i klienci w istniejącym rozwiązaniu

Drugi diagram pokazuje odwołania projektów C# oraz wywołanie HTTP klienta ustawień. Nazwy `native` i `web` w CLI wybierają reguły konfiguracji. Nie uruchamiają hostów.

```mermaid
flowchart LR
    Angular[Angular] -. HTTP .-> Web[OpenBullet2.Web]
    Web --> Core[OpenBullet2.Core]
    Native[OpenBullet2.Native WPF] --> Core
    Core --> R[RuriLib]
    Console[OpenBullet2.Console] --> R
    R --> H[RuriLib.Http]
    R --> P[RuriLib.Parallelization]
    R --> X[RuriLib.Proxies]
    H --> X
    WU[OpenBullet2.Web.Updater] --> U[OpenBullet2.Updater.Core]
    NU[OpenBullet2.Native.Updater] --> U
```

## Kolejność kolejnych prac

Poniższe pozycje są propozycją kolejnych zmian.

| Priorytet | Moduł i zakres | Zależność | Warunek odbioru |
|---|---|---|---|
| 1 | Raportowanie | `ReportDocument`, CLI i JavaFX | Sprawdzić dostępność raportów HTML i PDF dla użytkowników czytników ekranu. |
| 2 | Integracja Web | [HealthController](../../OpenBullet2.Web/Controllers/HealthController.cs), `SafeSettingsHandler`, host HTTPS | Potwierdzić dostępność HTTP niezależnie od ustawień oraz odrzucanie nieuwierzytelnionych żądań ustawień na rzeczywistym hoście. |
| 3 | Testy pulpitu i dystrybucja | [Widok JavaFX](DESKTOP.md), [WPF](../../OpenBullet2.Native/Views/Pages/OBSettings.xaml) | Ręcznie sprawdzić klawiaturę, skalowanie 125–200% i renderowanie tekstu na fizycznych ekranach Windows i Linux. Sprawdzić kreator, skróty i [próbne podpisanie wydania](WYDANIA.md) w chronionych środowiskach. |

### Wygląd na pulpicie

Etap 4b obejmuje dziewięć widoków ze wspólną nawigacją i obsługą błędów. Diagnostyka korzysta z mechanizmu kontroli integralności SQLite używanego przez CLI. Formularz ogólny sprawdza poprawność danych i przywraca domyślne preferencje lokalne. [Moduł JavaFX](DESKTOP.md) obsługuje wybór motywu, podgląd kolorów i zapis ustawień z kopią poprzednich wartości. Testy sceny korzystają z trybu Headless. Pozostałe ekrany WPF nadal działają w C#.

### Odczyt Web

Etap 4a zakończony na poziomie modułu. [Obsługa HTTP](CORE.md#ograniczony-odczyt-ustawień-przez-http) udostępnia ograniczony widok i wymaga dostawcy tożsamości hosta. Przed przełączeniem klienta Angular pozostają integracja z rzeczywistym uwierzytelnianiem, HTTPS i testy całego połączenia.

### Wspólny model Web i Desktop

Etap 3 zakończony. [Czytnik i model ustawień](CORE.md#ustawienia-web-i-desktop-bez-sqlite) można uruchomić bez SQLite. Wybór motywu jest sprawdzany osobno. Pełna diagnostyka nadal zgłasza brak bazy. Pierwszy widok JavaFX korzysta z tego samego czytnika.

### Zgodność widoków ustawień

Etap 2 zakończony. [Wspólne testy kontraktów](MODELE.md#test-zgodności-widoków-json) obejmują 16 par widoków z pięcioma polami ograniczonego DTO i czterema polami wyglądu. Testy JUnit wchodzą do liczby testów ustawień. CI osobno sprawdza serializację C# i typy TypeScript.

### Wybór bazy dla podpisanych kopii

Etap 1 zakończony. [Wspólna konfiguracja](MODELE.md#podpisana-sesja-kopii) przekazuje katalog danych i niezależną ścieżkę SQLite do sesji kopii. Dla Web obowiązuje `DefaultConnection`, a dla Native plik `OpenBullet.db` obok ustawień. Wariant jednokatalogowy i format podpisu pozostają zgodne.

[Testy](../../java/openbullet-migration/src/test/java/org/openbullet/migration/MigrationRehearsalTest.java) używają dwóch baz o identycznej nazwie i schemacie, lecz różnych liczbach wierszy. Sprawdzają wynik odtworzenia, niezmienność obu źródeł, wybór pliku przez środowisko i odmowę zastąpienia brakującej bazy Web innym plikiem.

Po zakończeniu każdego etapu zaktualizować liczniki, link do CI i zakres obsługi w [planie głównym](README.md#2-kolejność-migracji-pozostałych-części). Przed przełączeniem hostów nadal obowiązuje [plan powrotu](README.md#3-przełączenie-i-powrót-do-poprzedniej-wersji).
