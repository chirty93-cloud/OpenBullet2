# Stan migracji i mapa zależności

Stan prac na gałęzi `migration/java-27`. **Działa lokalna diagnostyka i próba migracji offline.** Diagnostyka i podpisana kopia korzystają ze wspólnego wyboru bazy przez `ApplicationBootstrap.Prepared`. Serwer HTTP i aplikacja desktopowa nadal korzystają z implementacji C#.

## Co już działa

| Moduł Maven | Pliki produkcyjne Java | Testy Linux | Dostępne funkcje i granice |
|---|---:|---:|---|
| [rurilib-values](../../java/rurilib-values/pom.xml) | 21 | 257 | Konwersje, czas, kolekcje, kompresja i lokalne pliki. [Audyt API](API.md) klasyfikuje 143 metody C# w wybranym zakresie, w tym 128 z odpowiednikiem w Javie. |
| [openbullet-settings](../../java/openbullet-settings/pom.xml) | 14 | 180 | Preferencje, wygląd, motywy, kopie i dwa widoki JSON. Lokalny model wyglądu obejmuje 24 właściwości, zapis wyglądu obejmuje cztery. |
| [openbullet-database](../../java/openbullet-database/pom.xml) | 16 | 112 | JDBC, transakcje, kopie SQLite, odtwarzanie, kontrola schematu i kluczy, repozytoria administracyjne. Kontrola siedmiu tabel nie oznacza pełnego mapowania siedmiu encji. |
| [openbullet-migration](../../java/openbullet-migration/pom.xml) | 8 | 128 | Konfiguracja, lokalny odczyt danych, CLI, raporty, porównania, rotacja i odzyskiwanie historii. Osobno działają próby migracji i podpisane sesje kopii. |
| **Razem** | **59** | **677** | **Cztery moduły Java 27** |

Liczby plików obejmują `src/main/java`. Wyniki testów pochodzą z pełnego `clean verify` z bazami EF Core. [CI](https://github.com/chirty93-cloud/OpenBullet2/actions/workflows/java-values.yml?query=branch%3Amigration%2Fjava-27) zakończyło się sukcesem na Ubuntu i Windows dla en-US/UTC oraz pl-PL/Europe/Warsaw. Na Windows dwa testy dowiązań symbolicznych są pomijane. Dwanaście testów awarii procesu wchodzi już w liczbę testów modułu migracji.

[Inwentaryzacja Core](CORE.md#pokrycie-w-javie-27) obejmuje 53 typy. Dziewięć ma pełne lub częściowe odwzorowanie w zakresie opisanym w tabeli Core. Trzy są zachowywane w JSON bez interpretacji, jeden wymaga przeglądu ochrony danych, a 40 pozostaje poza zakresem administracyjnym. Nie ma wiarygodnego procentu ukończenia całej aplikacji. Inwentaryzacja Core nie obejmuje kosztu przeniesienia hostów, interfejsów ani dystrybucji.

## Mapa zależności

Strzałka prowadzi od konsumenta do bezpośredniej zależności. Pierwszy diagram pokazuje zależności produkcyjne [projektu Maven](../../java/pom.xml). Pomija testy, narzędzia budowania i zależności przechodnie.

```mermaid
flowchart LR
    M[openbullet-migration] --> S[openbullet-settings]
    M --> D[openbullet-database]
    M --> G[Gson]
    S --> G
    D --> X[Xerial SQLite JDBC]
    D --> T[Google Tink]
    V[rurilib-values] --> J[java.base]
```

`rurilib-values` pozostaje samodzielny. Gson jest tam zależnością testową. [EmptyCore](../../java/tools/EmptyCore) wykorzystuje .NET i EF Core do przygotowania baz testowych. Uruchomienie lokalnego JAR-a wymaga Javy i sąsiedniego katalogu `lib`.

### Połączenia między usługami

| Konsument | Zależności i odpowiedzialność |
|---|---|
| [AdminCli](../../java/openbullet-migration/src/main/java/org/openbullet/migration/AdminCli.java) | `config` korzysta z konfiguracji startowej. `diagnose` uruchamia odczyt aplikacji. `integrity` używa bezpośrednio wzorca schematu i pełnej kontroli SQLite. `report` łączy wyniki obu odczytów. |
| [ApplicationBootstrap](../../java/openbullet-migration/src/main/java/org/openbullet/migration/ApplicationBootstrap.java) | Wybiera ścieżki przez `UserDataDirectoryProvider` i przygotowuje `ApplicationDiagnostics`. [ApplicationService](../../java/openbullet-migration/src/main/java/org/openbullet/migration/ApplicationService.java) łączy `OpenBulletSettingsService` z `AdministrativeService`. |
| [ReportHistory](../../java/openbullet-migration/src/main/java/org/openbullet/migration/ReportHistory.java) | Korzysta z plików JSON, blokady i sumy SHA-256. Weryfikacja archiwum działa bez otwierania SQLite. Wynik weryfikacji archiwum jest niezależny od stanu opisanej bazy. |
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

Poniższe pozycje są propozycją kolejnych zmian. Etapy 2 i 3 wykorzystują istniejące moduły Maven. Nazwy dwóch nowych modułów są robocze.

| Priorytet | Moduł i zakres | Zależność | Warunek odbioru |
|---|---|---|---|
| 2 | `openbullet-settings` — porównanie widoków JSON między C#, Javą i TypeScript | [SafeOpenBulletSettingsDto](../../OpenBullet2.Web/Dtos/Settings/SafeOpenBulletSettingsDto.cs), [OBCustomizationSettingsDto](../../OpenBullet2.Web/Dtos/Settings/OBCustomizationSettingsDto.cs), [typy Angular](../../openbullet2-web-client/src/app/main/dtos/settings/ob-settings.dto.ts) | Porównać obiekty po serializacji dla danych domyślnych i zmienionych. Wymagać dokładnie pięciu pól w ograniczonym widoku i czterech w widoku wyglądu, zgodnych nazw, typów i wartości enum. Sekrety i nieznane pola lokalne pozostają poza odpowiedzią. |
| 3 | `openbullet-migration` — model odczytu ustawień niezależny od SQLite | Wynik 2 i `OpenBulletSettingsService.load()` | Odczyt samego wyglądu działa bez bazy i listy gości. Testy rozróżniają błędny JSON i brak motywu. Pełne `diagnose` nadal wykrywa niedostępną bazę. |
| 4a | `openbullet-web-settings` — ograniczony odczyt ustawień | Wyniki 2–3, przegląd uprawnień, [SettingsController](../../OpenBullet2.Web/Controllers/SettingsController.cs) i [klient Angular](../../openbullet2-web-client/src/app/main/services/settings.service.ts) | Uzgodnić kontrakt OpenAPI dla `GET settings/safe`, sprawdzić dostęp dozwolony i odmowę oraz zgodność z bieżącym klientem. |
| 4b | `openbullet-desktop-settings` — lokalny podgląd wyglądu w JavaFX | Wynik 3 oraz [widok WPF](../../OpenBullet2.Native/Views/Pages/OBSettings.xaml) | Na Windows porównać wybór motywu, czytelność po skalowaniu, lokalizację i obsługę klawiaturą. Ten etap może przebiegać równolegle z 4a. |

### Wybór bazy dla podpisanych kopii

Etap 1 zakończony. [Wspólna konfiguracja](MODELE.md#podpisana-sesja-kopii) przekazuje katalog danych i niezależną ścieżkę SQLite do sesji kopii. Dla Web obowiązuje `DefaultConnection`, a dla Native plik `OpenBullet.db` obok ustawień. Wariant jednokatalogowy i format podpisu pozostają zgodne.

[Testy](../../java/openbullet-migration/src/test/java/org/openbullet/migration/MigrationRehearsalTest.java) używają dwóch baz o identycznej nazwie i schemacie, lecz różnych liczbach wierszy. Sprawdzają wynik odtworzenia, niezmienność obu źródeł, wybór pliku przez środowisko i odmowę zastąpienia brakującej bazy Web innym plikiem.

Po zakończeniu każdego etapu zaktualizować liczniki, link do CI i zakres obsługi w [planie głównym](README.md#2-kolejność-migracji-pozostałych-części). Przed przełączeniem hostów nadal obowiązuje [plan powrotu](README.md#3-przełączenie-i-powrót-do-poprzedniej-wersji).
