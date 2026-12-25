# Plan migracji do Javy 27

[Stan migracji i mapa zależności](POSTEP.md) zestawiają działające moduły, wyniki CI i kolejne zadania wraz z warunkami odbioru.

[Lokalne testy E2E Core](../../java/tools/CoreE2E/README.md) sprawdzają ustawienia C# i Javy, migracje EF Core, odzyskiwanie SQLite oraz raporty Native i Web w prywatnym systemie plików z blokadą gniazd IP.

[Plany migracji modeli Core i Web](MODELE.md) opisują przygotowanie plików, mapowanie pól, warunki odbioru i powrót do poprzedniej wersji.

[Inwentaryzacja Core](CORE.md) pokazuje pokrycie modeli, zależności i kolejność dalszych prac.

**Dziesięć modułów działa na JDK 27.** [openbullet-scenarios](../../java/openbullet-scenarios/README.md) obsługuje wersjonowane osie czasu i bibliotekę dla [edytora JavaFX](DESKTOP.md#scenariusze). [openbullet-simulation](../../java/openbullet-simulation/README.md) ocenia ciągłość działania zabezpieczeń na jednej lub wielu równoległych osiach czasu. [openbullet-reporting](../../java/openbullet-reporting) obsługuje dokumenty Markdown, HTML i PDF dla porównań wydań, symulacji, diagnostyki i integralności bazy. [openbullet-app-info](../../java/openbullet-app-info) dostarcza wersję kompilacji, licencję, historię zmian i listę współtwórców dla [pulpitu](DESKTOP.md#o-programie) oraz CLI. Web ma osobną [kontrolę dostępności](CORE.md#dostępność-http).

[rurilib-values](../../java/rurilib-values) zawiera konwersję rozmiarów, czasu i typów prostych, operacje na tekście, kolekcjach i plikach lokalnych, kodowanie bajtów oraz kompresję GZip. Biblioteka korzysta wyłącznie z `java.base`. W tym module JUnit i Gson służą do testów.

[openbullet-settings](../../java/openbullet-settings) obsługuje ustawienia wyglądu w lokalnym JSON, [motywy CSS](MODELE.md#e-motywy-css) i oba widoki dla klienta przeglądarkowego. Do odczytu i zapisu JSON używa Gson 2.15.0.

[openbullet-desktop-settings](../../java/openbullet-desktop-settings) udostępnia [wspólne okno JavaFX](DESKTOP.md) z boczną nawigacją, ustawieniami, historią i odczytem integralności SQLite. Edycja ustawień działa również bez pliku bazy. [Instalatory MSI i DEB](DESKTOP.md#instalacja-bez-jdk) zawierają środowisko Java 27.

[Testy instalacji i aktualizacji oraz podpisywanie i publikacja wydań](WYDANIA.md)

[openbullet-web-settings](../../java/openbullet-web-settings) obsługuje [ograniczony odczyt ustawień przez HTTP](CORE.md#ograniczony-odczyt-ustawień-przez-http). Moduł dostarcza procedurę obsługi żądania do osadzenia w serwerze JDK oraz [kontrakt OpenAPI 3.1](../../java/openbullet-web-settings/src/main/resources/openapi.json).

[openbullet-database](../../java/openbullet-database) tworzy, sprawdza i odtwarza kopie SQLite przez sterownik Xerial SQLite JDBC 3.55.0.0. Szyfrowanie strumieniowe zapewnia Google Tink 1.24.0. [Wspólna warstwa JDBC](CORE.md#połączenia-i-transakcje-jdbc) obsługuje połączenia i transakcje. Moduł zawiera także [model Entity i kontrakty identyfikatorów JDBC](CORE.md#3-granica-warstwy-danych), [mapowanie wartości SQLite](CORE.md#wartości-skalarne-sqlite) i [bazowe repozytorium JDBC](CORE.md#repozytoria-jdbc). Pierwszą implementacją dla tabeli aplikacji jest [repozytorium gości](CORE.md#repozytorium-gości). [Usługa administracyjna](CORE.md#usługa-administracyjna) łączy [odczyt widoku gości i kontrolę kluczy](CORE.md#repozytoria-tylko-do-odczytu).

[ApplicationBootstrap](CORE.md#konfiguracja-startowa) wczytuje `appsettings.json`, stosuje nadpisania środowiskowe i sprawdza pierwszy odczyt. [Diagnostyka](CORE.md#logowanie-i-diagnostyka) rejestruje etapy i kategorie błędów. [ApplicationService](CORE.md#warstwa-aplikacyjna-native-i-web) w module `openbullet-migration` udostępnia lokalny odczyt ustawień, raportu integralności i widoku gości dla konfiguracji Native i Web.

[openbullet-migration](../../java/openbullet-migration) łączy kontrolę ustawień i bazy w [jedną próbę offline](MODELE.md#próba-łączna-a–d). Opcjonalnie obejmuje też [katalog motywów](MODELE.md#próba-z-motywami). [Próba odtworzenia](MODELE.md#próba-z-szyfrowanych-kopii) sprawdza te same dane bez dostępu do aktywnej instalacji. [Podpisana sesja](MODELE.md#podpisana-sesja-kopii) wykrywa zamianę plików między zestawami. [VerifySession](MODELE.md#weryfikacja-bez-odszyfrowania) sprawdza przeniesiony zestaw bez haseł.

| Zakres | Liczba testów |
|---|---:|
| Rozmiary i czas, w tym 16 przypadków z [kontrakty.json](kontrakty.json) | 31 |
| Kodowanie bajtów i kompresja | 21 |
| Konwersje bajtów, UTF-8 i operacje tekstowe | 40 |
| Parsowanie i konwersje między typami prostymi | 62 |
| Listy i słowniki tekstowe | 17 |
| Iteratory, kopiowanie i tasowanie kolekcji | 12 |
| Nazwy plików, ścieżki i liczenie wierszy | 31 |
| Współbieżny dostęp do plików i blokady kluczy | 15 |
| Formatowanie łańcucha wyjątków | 4 |
| Konwersje dynamiczne | 4 |
| Głębokie kopiowanie obiektów | 9 |
| Formatowanie czasu trwania i nazw | 6 |
| Podział tekstu na argumenty | 5 |
| Ustawienia wyglądu i widoki przeglądarkowe | 20 |
| Zapis, kopia i przywracanie wyglądu | 9 |
| Szyfrowana kopia całego dokumentu | 8 |
| Połączenia JDBC, transakcje i błędy SQLite | 10 |
| Odzyskiwanie danych po przerwaniu procesu i uszkodzeniu pliku | 5 |
| Model Entity i konwersja identyfikatorów JDBC | 12 |
| IRepository i DbRepository na SQLite | 9 |
| Repozytorium gości na tabeli testowej | 6 |
| Odczyt widoku gości bez kolumn poufnych | 2 |
| Kontrola kluczy encji na bazach EF Core | 6 |
| Usługa administracyjna i spójny odczyt SQLite | 6 |
| Wspólna warstwa aplikacyjna Native i Web | 6 |
| [Model wyglądu i odczyt bez SQLite](CORE.md#ustawienia-web-i-desktop-bez-sqlite) | 5 |
| Konfiguracja odczytu ustawień bez bazy Native i Web | 4 |
| Konfiguracja startowa Native i Web | 16 |
| Diagnostyka startowa, filtrowanie logów i błędy | 9 |
| Lokalny interfejs CLI | 38 |
| Odzyskiwanie historii po awarii procesu | 12 |
| Repozytorium gości na kopii bazy EF Core | 1 |
| Integralność relacji po usunięciu gościa i wycofaniu transakcji | 5 |
| DateTime, wartości logiczne, tekst i NULL w SQLite | 17 |
| Zgodność kluczy z bazą EF Core | 1 |
| Kopie i odtwarzanie SQLite | 14 |
| Szyfrowane kopie SQLite | 7 |
| Zgodność schematu SQLite i historii migracji | 11 |
| Migracje schematu na kopii SQLite | 9 |
| Przeniesienie preferencji i [kontrakty Web](MODELE.md#test-zgodności-widoków-json) | 26 |
| Zgodność przenoszonej bazy Core | 2 |
| Próba łączna ustawień i SQLite | 7 |
| Próba na pustych bazach utworzonych przez EF Core | 1 |
| Wznowienie aktualizacji EF Core z czterech wersji pośrednich | 4 |
| Zachowanie wersji EF Core w historii migracji | 1 |
| Odtwarzanie zaszyfrowanej kopii po migracji i powrót do poprzedniego schematu | 2 |
| Motywy CSS i lista ThemeDto | 20 |
| Próba łączna z motywami CSS | 7 |
| Katalog danych i wybór bazy Native i Web | 16 |
| Kanał aktualizacji i zgodność kopii preferencji | 14 |
| Wspólna usługa ustawień | 9 |
| Wygląd i motywy we wspólnej usłudze | 7 |
| Lokalny język interfejsu i ostrzeżenia | 14 |
| Zapis i cofanie zmian języka i ostrzeżeń | 15 |
| Szyfrowana kopia języka i ostrzeżeń | 7 |
| Szyfrowana kopia czterech ustawień wyglądu | 7 |
| Szyfrowana kopia katalogu motywów | 10 |
| Próba odtworzenia trzech szyfrowanych kopii | 6 |
| Podpisany zestaw trzech szyfrowanych kopii | 6 |
| Weryfikacja podpisanego zestawu bez odszyfrowania | 8 |
| Wybór źródeł podpisanej kopii Native i Web | 5 |
| Informacje o aplikacji | 11 |
| Raportowanie, wykresy, odczyt archiwum i kontrola jakości danych | 15 |
| [Dostępność HTTP](CORE.md#dostępność-http) | 2 |
| [HTTP ustawień Web i kontrola dostępu](CORE.md#ograniczony-odczyt-ustawień-przez-http) | 28 |
| [Szyfrowana historia preferencji](DESKTOP.md#szyfrowana-historia-preferencji) | 5 |
| [Zmiana hasła, transfer i odzyskiwanie archiwum](DESKTOP.md#przenoszenie-i-odzyskiwanie-historii) | 7 |
| [Pulpit JavaFX, ustawienia, historia, diagnostyka i aktualizacje](DESKTOP.md) | 73 |
| [Symulacja dostępności zabezpieczeń](../../java/openbullet-simulation/README.md) | 21 |
| [Osie czasu, biblioteka i kontrola scenariuszy JSON](../../java/openbullet-scenarios/README.md) | 20 |
| **Razem** | **881** |

Pełny zestaw na Linuksie obejmuje 881 testów. Na Windows oczekujemy 879 wykonanych testów i dwóch pominiętych testów dowiązań symbolicznych. Lokalnie bez zmiennej `EMPTY_CORE_FIXTURES` JUnit pomija też [testy na bazach EF Core](MODELE.md#test-z-ef-core).

[Audyt API](API.md) modułu `rurilib-values` zestawia 143 metody C# z odpowiednikami i testami Javy. Opisuje także ograniczenia i różnice w zachowaniu.

### Lokalne CLI

[AdminCli](../../java/openbullet-migration/src/main/java/org/openbullet/migration/AdminCli.java) wykonuje lokalne kontrole tylko do odczytu. Zbuduj pakiet na JDK 27 z katalogu `java` poleceniem `./mvnw -B clean verify`. Przejdź do `openbullet-migration/target`. Przy przenoszeniu zachowaj plik JAR razem z sąsiednim katalogiem `lib`. Poniższe przykłady używają przykładowych ścieżek bezwzględnych.

```sh
java -jar openbullet-migration-0.1.0-SNAPSHOT.jar --help
java -jar openbullet-migration-0.1.0-SNAPSHOT.jar --version
java -jar openbullet-migration-0.1.0-SNAPSHOT.jar --license
java -jar openbullet-migration-0.1.0-SNAPSHOT.jar changelog
java -jar openbullet-migration-0.1.0-SNAPSHOT.jar changelog --list
java -jar openbullet-migration-0.1.0-SNAPSHOT.jar changelog 2.0.1
java -jar openbullet-migration-0.1.0-SNAPSHOT.jar changelog --search "2024-07"
java -jar openbullet-migration-0.1.0-SNAPSHOT.jar changelog --between 0.2.5 0.3.1
java -jar openbullet-migration-0.1.0-SNAPSHOT.jar changelog --between 0.2.5 0.3.1 --list
java -jar openbullet-migration-0.1.0-SNAPSHOT.jar changelog --between 0.2.5 0.3.1 --search "2024-07-01"
java -jar openbullet-migration-0.1.0-SNAPSHOT.jar changelog --between 0.2.5 0.3.1 --export zmiany.md
java -jar openbullet-migration-0.1.0-SNAPSHOT.jar changelog --between 0.2.5 0.3.1 --export zmiany.html
java -jar openbullet-migration-0.1.0-SNAPSHOT.jar changelog --between 0.2.5 0.3.1 --search "2024-07-01" --export zmiany.pdf
java -jar openbullet-migration-0.1.0-SNAPSHOT.jar diagnose native /srv/desktop /srv/reference.db --export diagnostyka.md
java -jar openbullet-migration-0.1.0-SNAPSHOT.jar integrity /srv/copy.db /srv/reference.db --export integralnosc.pdf
java -jar openbullet-migration-0.1.0-SNAPSHOT.jar report web /srv/web /srv/reference.db --history archiwum --keep 10 --export raport.html
java -jar openbullet-migration-0.1.0-SNAPSHOT.jar config native /srv/desktop
java -jar openbullet-migration-0.1.0-SNAPSHOT.jar diagnose web /srv/web /srv/reference.db
java -jar openbullet-migration-0.1.0-SNAPSHOT.jar integrity /srv/copy.db /srv/reference.db > report.json
java -jar openbullet-migration-0.1.0-SNAPSHOT.jar report native /srv/desktop /srv/reference.db > summary.json
```

- `--version` wypisuje wersję Maven, a `--license` pełną licencję projektu. Oba polecenia działają poza repozytorium i bez konfiguracji lub bazy.
- `changelog` wypisuje cały [CHANGELOG.md](../../CHANGELOG.md) z pakietu. Opcja `--list` wyświetla wersje z datami w kolejności pliku. Podanie dokładnej wersji wyświetla jej wpis. Opcja `--search` zwraca wersje z datami po dosłownym wyszukaniu frazy w nagłówkach i treści bez rozróżniania wielkości liter. Kod 1 oznacza brak wyników lub błąd odczytu, a 2 błędne argumenty. Polecenie działa offline bez SQLite i profilu.
- `changelog --between <od> <do>` wypisuje pełne wpisy po pierwszej wersji aż do drugiej włącznie, od najnowszego. Dodaj `--list` lub `--search <tekst>`, aby wypisać same wersje z datami w zakresie. Identyczne wersje dają pusty wynik i kod 0. Nieznana wersja zwraca kod 1, a odwrócona kolejność lub błędny format kod 2.
- Dodaj `--export <plik>` na końcu polecenia `changelog --between`. Rozszerzenie `.md`, `.html` lub `.pdf` wskazuje format. Opcjonalne `--search <tekst>` wybiera pełne wpisy do raportu. Katalog docelowy musi istnieć. Jeśli `java.exe` na Windows zmienia znaki spoza systemowej strony kodowej, podaj lokalny URI z kodowaniem procentowym UTF-8, np. `--export file:///C:/Raporty/Por%C3%B3wnanie%20wyda%C5%84.pdf`. Eksport zwraca kod 0 po zapisie, 1 dla pustego wyniku, istniejącego pliku lub błędu zapisu i 2 dla nieobsługiwanego rozszerzenia albo składni.
- `diagnose`, `integrity` i `report` przyjmują na końcu `--export <plik.md|plik.html|plik.pdf>`. Standardowe wyjście JSON pozostaje bez zmian. Zapisany dokument zawiera tylko wyniki kontroli, kody błędów i dostępne liczniki. Raport zbiorczy rozróżnia kontrole udane, nieudane i pominięte. Naruszenia i błędy zapisu zwracają kod 1, nieobsługiwane rozszerzenie kod 2. Historia JSON jest zapisywana przed eksportem, więc błąd zapisu dokumentu nie cofa archiwizacji.
- `config <native|web> <katalog>` sprawdza istniejący katalog bazowy, [konfigurację startową](CORE.md#konfiguracja-startowa) i nadpisania środowiskowe. Nie otwiera SQLite ani pliku preferencji.
- `diagnose <native|web> <katalog> <wzorzec>` wykonuje [pierwszy odczyt aplikacji](CORE.md#warstwa-aplikacyjna-native-i-web), łącznie z kontrolą schematu i kluczy. Zdarzenia diagnostyczne trafiają na stderr zgodnie z poziomem logowania.
- `integrity <baza> <wzorzec>` pomija konfigurację i preferencje. Sprawdza strony i indeksy przez `PRAGMA integrity_check`, porównuje schemat, zlicza nieprawidłowe identyfikatory oraz naruszenia kluczy obcych. Wszystkie kontrole badanej bazy korzystają z jednego stanu SQLite. Kontrola nie uwierzytelnia pochodzenia kopii.
- `report <native|web> <katalog> <wzorzec>` odczytuje konfigurację raz i automatycznie wykonuje obie kontrole na wskazanej przez nią bazie. Zwraca jeden dokument JSON z sekcjami `config`, `diagnose`, `integrity` oraz wspólnym polem `valid`. Każda sekcja ma status `passed`, `failed` lub `skipped`. Błąd konfiguracji pomija obie zależne kontrole. Błąd wspólnego wzorca oznacza niepowodzenie obu kontroli. Błąd preferencji nie blokuje sprawdzenia SQLite. Liczniki dotyczą dwóch osobnych odczytów, więc nie należy ich sumować. Aby uzyskać porównywalne wyniki, wstrzymaj zapisy na czas raportu.

#### Historia raportów i regresje

```sh
java -jar openbullet-migration-0.1.0-SNAPSHOT.jar report native /srv/desktop /srv/reference.db --history /srv/reports/native
java -jar openbullet-migration-0.1.0-SNAPSHOT.jar history /srv/reports/native
java -jar openbullet-migration-0.1.0-SNAPSHOT.jar compare /srv/reports/native/report-0000000001.json /srv/reports/native/report-0000000002.json
```

Powtórz pierwsze polecenie po zmianach w bazie. Opcja `--history` zapisuje także nieudane kontrole. Archiwum zawiera numerowane pliki JSON z czasem UTC w `recordedAt`. Bez tej opcji CLI nie tworzy historii. Zapis wymaga systemu plików obsługującego dowiązania twarde. Przy konflikcie równoległych zapisów ponów nieudany zapis. Domyślnie program zachowuje wszystkie raporty.

Używaj osobnego, zaufanego katalogu dla każdej bazy, wersji schematu i hosta. CLI odrzuca mieszanie Native i Web. Raporty nie zawierają identyfikatora bazy, więc porównanie wymaga samodzielnego doboru plików z tego samego źródła. Pliki wejściowe powinny być zapisane w UTF-8 i mieć do 16 KiB.

- `history` zwraca chronologiczny wykaz według numerów zapisu. Pole `baselineFile` wskazuje ostatni wcześniejszy raport z licznikami pełnej kontroli. Pierwszy pomiar ma trend `baseline`.
- `compare` przyjmuje dwa raporty zbiorcze, również zapisane wcześniej ze stdout. Podaj starszy jako pierwszy. Wynik pokazuje poprzednie i bieżące statusy oraz różnice liczników sekcji `integrity` w polach `invalidIdsDelta` i `foreignKeyViolationsDelta`.
- Wzrost choćby jednego licznika oznacza `regression`. Spadek bez wzrostów daje `improvement`, a identyczne liczniki dają `unchanged`. Brak pomiaru lub różna liczba tabel daje `unknown` bez różnic liczbowych. Trend dotyczy liczby naruszeń. Nie wykryje zmiany konkretnych wierszy przy identycznych licznikach.
- Kod 1 sygnalizuje też pustą historię, nieudany najnowszy raport, wynik `unknown`, błąd archiwizacji lub niepoprawne dane wejściowe. Poprawa z pozostałymi naruszeniami nadal daje kod 1. Wcześniejsza regresja nie blokuje sukcesu po naprawie.

#### Retencja i weryfikacja historii

```sh
java -jar openbullet-migration-0.1.0-SNAPSHOT.jar report native /srv/desktop /srv/reference.db --history /srv/reports/native --keep 30
java -jar openbullet-migration-0.1.0-SNAPSHOT.jar verify-history /srv/reports/native
```

- `--keep N` zachowuje **N najnowszych raportów łącznie z bieżącym**, także przy nieudanej diagnostyce. Wartość od 1 do 999999999 obowiązuje dla danego wywołania. Podawaj ją przy każdym zapisie w harmonogramie. Rotacja usuwa najstarsze pliki `report-NNNNNNNNNN.json` bez ponownego numerowania. Przy limicie 1 historia traci poprzedni punkt porównania.
- `verify-history` sprawdza poprawność struktury raportów, zgodność hosta, ciągłość numerów i sumę SHA-256 nazw oraz zawartości plików. Zwraca `valid` i `reportsVerified`. Kod 0 potwierdza spójność archiwum, nawet jeśli raport opisuje uszkodzoną bazę. Puste, niespójne lub niezweryfikowane archiwum daje kod 1. `history` i zapis również sprawdzają sumę. `compare` analizuje dwa pliki niezależnie od archiwum.
- Starsze archiwa można czytać przez `history` z polem `verified=false`. Po sprawdzeniu ich pochodzenia wykonaj pierwszy zapis bez `--keep`, aby utworzyć plik `.history.sha256`. Suma obejmuje stan od tego momentu. Przechowuj ją razem z raportami. Osoba z prawem zmiany raportów i sumy może podmienić oba, dlatego chroń katalog przed zapisem przez osoby nieuprawnione.
- Zapis wymaga blokad plików, dowiązań twardych i atomowego przenoszenia w obrębie katalogu. Zachowaj plik blokady `.history.lock`.

Archiwum można otworzyć w [centrum raportów JavaFX](DESKTOP.md#raporty) klawiszami Alt+8. Ekran umożliwia filtrowanie, zestawianie pomiarów i eksport [statystyk z wykresami](DESKTOP.md#trendy-i-zestawienia) do Markdown, HTML lub PDF.

#### Odzyskiwanie historii po awarii procesu

Po przerwaniu rotacji uruchom `verify-history <katalog>`. Polecenia `history`, `verify-history` oraz kolejny zapis z `--history` automatycznie podejmują odzyskiwanie. Zwykły odczyt spójnej historii działa bez prawa zapisu. Odzyskiwanie wymaga prawa zapisu i wyłącznej blokady. Nazwy `.rotation-<cyfry>` są zarezerwowane dla tymczasowych katalogów CLI.

- Przed atomową podmianą `.history.sha256` CLI sprawdza poprzedni zestaw raportów, przywraca przeniesione pliki i wycofuje nowy wpis. Ponów zapis, jeśli chcesz zachować przerwany pomiar.
- Po podmianie sumy CLI sprawdza zatwierdzone archiwum i kończy usuwanie wygasłych raportów. Sprawdź najnowszy wpis przez `history`, aby uniknąć powtórzenia pomiaru.
- Przerwane odzyskiwanie można wznowić tymi samymi poleceniami. W razie zajętej blokady zaczekaj na zakończenie działania drugiego procesu. Przy niezgodnej sumie, wielu katalogach rotacji lub nieznanym pliku w katalogu roboczym CLI przerywa operację. Zabezpiecz cały katalog, a w razie potrzeby przywróć razem raporty i sumę z zaufanej kopii.

[Testy odporności](../../java/openbullet-reporting/src/test/java/org/openbullet/reporting/HistoryRecoveryTest.java) zatrzymują osobną JVM przez `Runtime.halt` podczas zapisu, rotacji i odzyskiwania. Obejmują awarię procesu. Utrata zasilania i awaria nośnika mogą wymagać odtworzenia kopii zapasowej.

#### Pliki wejściowe i kody wyjścia

Wzorzec musi być osobnym zaufanym, zamkniętym plikiem SQLite zgodnej wersji, bez dzienników. Obie ścieżki baz muszą wskazywać różne zwykłe pliki. Raport na stdout zawiera wyłącznie status i zagregowane liczniki. Pola `integrityCheck` i `valid` rozróżniają poprawność struktury SQLite i całościowy wynik. Przy naruszeniach kluczy struktura może być poprawna.

| Kod wyjścia | Wynik |
|---|---|
| 0 | Kontrola zaliczona albo wyświetlono pomoc. |
| 1 | Wykryte naruszenia dają JSON z `valid=false`. Przy błędzie odczytu `report` zwraca JSON z kodem `error` w odpowiedniej sekcji i `valid=false`. Przy błędzie archiwum `verify-history` zwraca JSON z `valid=false`. Błąd zapisu historii lub odczytu przez `history` i `compare` daje `REPORT_ERROR` na stderr bez częściowego JSON. |
| 2 | Błędna składnia. CLI wypisuje pomoc na stderr. |

[Test pakietu](../../java/tools/verify_report.py) uruchamia JAR w CI na Windows i Linuksie dla en-US/UTC oraz pl-PL/Europe/Warsaw. Sprawdza oba hosty na kopii pustej bazy EF Core, ścieżki ze spacjami i polskimi znakami, treść JSON, strumień zdarzeń, niezmienność bazy i odrzucenie jej jako własnego wzorca. Każdy wariant CI zapisuje po udanej walidacji `report-native.json` i `report-web.json` w artefakcie `diagnostics-<system>-<język>`.

Przekierowanie `>` nadpisuje wskazany plik przed uruchomieniem programu. Wybierz nową ścieżkę raportu oddzielną od plików wejściowych. [Testy CLI](../../java/openbullet-migration/src/test/java/org/openbullet/migration/AdminCliTest.java) sprawdzają kody wyjścia, rozdzielenie strumieni i pomijanie danych prywatnych.

### Uruchomienie testów

Ustaw `JAVA_HOME` na pełny JDK 27. Z katalogu głównego repozytorium wykonaj poniższe polecenia. W systemie Windows użyj `.\mvnw.cmd` zamiast `./mvnw`.

```sh
cd java
./mvnw -B clean verify
```

Przy pierwszym uruchomieniu wrapper pobiera Maven 3.10.3, sprawdza jego SHA-256, a Maven pobiera zależności z Maven Central. W systemie Linux potrzebne jest narzędzie `unzip` do rozpakowania zweryfikowanego pliku ZIP. Po zapełnieniu pamięci podręcznej można użyć `./mvnw -o clean verify`. Każdy moduł zapisuje własny plik JAR w `target/` i raporty XML w `target/surefire-reports/`.

### Zakres planu

Plan dotyczy rewizji `6b244ac7`. Obejmuje decyzje dla całego repozytorium. Zakładam przeniesienie kodu aplikacyjnego do Javy, w tym zastąpienie WPF, oraz zachowanie klienta Angular jako osobnego artefaktu przeglądarkowego. Jeżeli wymogiem jest również usunięcie TypeScriptu, w etapie 4 przewiduję osobną wymianę klienta. Poza zakresem portu pozostają automatyzacja ataków na konta, obchodzenie zabezpieczeń i obsługujące je mechanizmy. Ich wyłączenie oznacza świadome ograniczenie zgodności funkcjonalnej.

## 1. Od czego zacząć w RuriLib

[Rozwiązanie](../../OpenBullet2.slnx) zawiera 20 projektów .NET. Dodatkowy projekt narzędziowy jest poza rozwiązaniem. Poniższe liczby obejmują śledzone pliki `.cs` w katalogach produkcyjnych i odpowiadających im katalogach `.Tests`. Liczba plików testowych nie określa liczby testów.

| Biblioteka | Kod | Testy | Bezpośrednie zależności projektowe biblioteki | Decyzja dla pierwszej wersji |
|---|---:|---:|---|---|
| [RuriLib](../../RuriLib/RuriLib.csproj) | 404 | 130 | Http, Parallelization, Proxies | Wydzielić czyste funkcje. Rozpocząć od dwóch klas niezależnych od pozostałych projektów. |
| [RuriLib.Http](../../RuriLib.Http/RuriLib.Http.csproj) | 39 | 14 | Proxies | Nie przenosić stosu sieciowego do biblioteki wartości. Dla zwykłych potrzeb aplikacji, np. odczytu metadanych wydania, ocenić standardowy klient JDK osobno. |
| [RuriLib.Parallelization](../../RuriLib.Parallelization/RuriLib.Parallelization.csproj) | 10 | 1 | brak | Pominąć własny silnik wykonawczy. Wymagania lokalnych operacji plikowych ocenić w module, który ich potrzebuje. |
| [RuriLib.Proxies](../../RuriLib.Proxies/RuriLib.Proxies.csproj) | 15 | 2 | brak | Wyłączyć z dystrybucji. Sprawdzić, czy nowe moduły nie wymagają tej biblioteki nawet pośrednio. |
| **Razem** | **468** | **147** | | |

Referencje w `.csproj` obejmują całą bibliotekę. [SizeConverter](../../RuriLib/Functions/Conversion/SizeConverter.cs) i [TimeConverter](../../RuriLib/Functions/Time/TimeConverter.cs) korzystają tylko z bibliotek systemowych. Ich testy działają po odłączeniu pozostałych projektów. Dlatego nie trzeba najpierw migrować całego drzewa zależności.

### Pierwsze trzy zmiany do przeglądu

| Zmiana | Zadanie | Warunek odbioru |
|---|---|---|
| 1. Narzędzia | Dodać w `java/` Maven Wrapper, moduł `rurilib-values` i JUnit Jupiter. Przypiąć sprawdzone wersje narzędzi i sumę kontrolną dystrybucji Mavena. Ustawić `maven.compiler.release=27`, bez funkcji preview. | W czystym środowisku `java -version`, `javac -version` i `./mvnw -version` wskazują JDK 27. Kompilacja z testem kontrolnym działa na Linuxie i Windows. Brak testów przerywa CI. |
| 2. Rozmiary | Przenieść formatowanie jako funkcję przyjmującą liczbę bajtów typu `long`, jednostkę, podstawę i precyzję. Czytać wspólny JSON jako zasób testowy. | Wszystkie przypadki S01–S08 przechodzą przy ustawieniach regionalnych `pl-PL` i `en-US`. Wyniki tekstowe są identyczne znak po znaku. |
| 3. Czas | Użyć `Instant` dla punktu w czasie, oddzielnych metod dla sekund i milisekund oraz jawnej strefy UTC. | Przechodzą T01–T08 i ponownie S01–S08. Polecenie `cd java && ./mvnw -B clean verify` kończy się powodzeniem w czystym środowisku. Raport wymienia każdy identyfikator dokładnie raz na konfigurację. |

[Zadanie CI](../../.github/workflows/java-values.yml) uruchamia te same testy na Linuksie i Windows w konfiguracjach `pl-PL` z czasem Europe/Warsaw i `en-US` z czasem UTC. W raportach XML każdy przypadek referencyjny ma identyfikator z JSON.

### Jak czytać dane referencyjne

- **S01–S04** pochodzą z [SizeConverterTests](../../RuriLib.Tests/Functions/Conversion/SizeConverterTests.cs). S05–S08 dodają zero, granice 1000 i 1024 oraz wartość ujemną. Pole `bytes` zawsze oznacza bajty. `bits` wpływa na wynik, a `binary` wybiera podstawę 1024. Zachować kropkę, zera końcowe i kolejność zaokrąglania. Przykładowo 1000 bajtów daje `1.00 KB`, a zero w trybie bitowym daje `0 bit`.
- **T01–T06** odpowiadają [TimeConverterTests](../../RuriLib.Tests/Functions/Time/TimeConverterTests.cs). W `parseUtc` porównywać chwilę i strefę, w `formatUtc` dokładny tekst z trzema cyframi milisekund i końcowym `Z`. T07 i T08 dotyczą czasu przed 1970 r. Dla `1969-12-31T23:59:59.500Z` konwersja C# do całych sekund obcina do zera. Java zwraca z `getEpochSecond()` wartość `-1`. Pierwsza wersja powinna zachować wynik C# równy `0`.
- **Weryfikacja źródła** objęła 10 oryginalnych testów xUnit i jeden dodatkowy test porównujący wszystkie 16 przypadków z implementacją C#. Uruchomiono je na .NET 10 w osobnym projekcie tymczasowym zawierającym te dwie klasy i ich testy. Oba przebiegi, UTC i Europe/Warsaw, zakończyły się wynikiem 11/11. Dziesięć przypadków w JSON powtarza oryginalne testy. To 16 różnych przypadków.
- **Granice zgodności.** [SizeConverter](../../java/rurilib-values/src/main/java/org/openbullet/rurilib/values/SizeConverter.java) zgłasza `ArithmeticException` dla `Long.MIN_VALUE`. Precyzję spoza zakresu 0–14 odrzuca także dla zera, dla którego C# pomija walidację. [TimeConverter](../../java/rurilib-values/src/main/java/org/openbullet/rurilib/values/TimeConverter.java) obsługuje lata 1–9999 UTC. Parser jednoargumentowy przyjmuje wyłącznie daty w formacie `2020-04-18T00:00:00.000Z`. Dowolne wzorce .NET i daty bez strefy pozostają poza pierwszą wersją.

### Daty z podanym formatem

`TimeConverter.parseUtc(text, format)` przyjmuje podzbiór wzorców .NET. Po `yyyy-MM-ddTHH:mm:ss` można dodać kropkę i od jednego do siedmiu znaków `f`. Wymagana końcówka to `Z` albo `zzz` dla przesunięcia od −14:00 do +14:00. Parser usuwa białe znaki na brzegach tekstu. Wewnątrz wymaga dokładnego dopasowania.

Przykładowo `parseUtc("2024-02-29T01:00:00.1234567+02:30", "yyyy-MM-ddTHH:mm:ss.fffffffzzz")` zwraca chwilę `2024-02-28T22:30:00.1234567Z`. Porównanie z .NET 10 objęło 32 przypadki z ośmioma poziomami precyzji i czterema wariantami strefy. Wszystkie zwróciły tę samą chwilę.

### Kodowanie bajtów i kompresja

| Źródło C# | API w pakiecie `org.openbullet.rurilib.values` | Zasady zgodności |
|---|---|---|
| [Base64Converter](../../RuriLib/Functions/Conversion/Base64Converter.cs) | `toBase64String`, `toByteArray` | Zwykły Base64 pomija kropki oraz spacje, tabulatory i znaki końca wiersza. Wymaga pełnych czwórek. Wariant URL zapisuje tekst bez dopełnienia i odtwarza je podczas odczytu. |
| [HexConverter](../../RuriLib/Functions/Conversion/HexConverter.cs) | `toHexString`, `toByteArray` | Zapis małymi literami. Odczyt usuwa spacje i prefiksy `0x`. Przy nieparzystej liczbie cyfr domyślnie dodaje zero z lewej. |
| [BinaryConverter](../../RuriLib/Functions/Conversion/BinaryConverter.cs) | `toBinaryString`, `toByteArray` | Najstarszy bit jest pierwszy. Po usunięciu spacji odczyt domyślnie dopełnia cały napis z lewej do wielokrotności ośmiu bitów. |
| [GZip](../../RuriLib/Helpers/GZip.cs) | `zip(byte[])`, `unzip(byte[], int maxOutputBytes)` | Limit rozpakowanych bajtów obejmuje wszystkie połączone strumienie. Przekroczenie limitu kończy się wyjątkiem `IOException`. Java akceptuje pustą tablicę z .NET i zapisuje puste dane jako prawidłowy strumień GZip. |

Dla zapisu binarnego i szesnastkowego wywołanie `toByteArray(text, false)` odrzuca niepełny bajt. Oba konwertery wymagają cyfr właściwej podstawy. Odrzucają znak plus, który w niektórych pozycjach dopuszcza `Convert.ToByte` w C#.

Podczas migracji sprawdzono wymianę danych w obu kierunkach między .NET 10 a JDK 27 na 515 próbkach. Zestaw obejmował pustą tablicę, tekst UTF-8, wszystkie wartości bajtu i 512 pseudolosowych tablic o długościach 1–512. Dla GZip porównano zawartość po rozpakowaniu. Stałe testy regresji to [ByteConverterTest](../../java/rurilib-values/src/test/java/org/openbullet/rurilib/values/ByteConverterTest.java) i [GZipTest](../../java/rurilib-values/src/test/java/org/openbullet/rurilib/values/GZipTest.java). Ten drugi zawiera strumień wygenerowany w .NET.

### Typy proste, UTF-8 i operacje tekstowe

| API w Javie | Odpowiednik C# | Zachowanie i testy |
|---|---|---|
| [PrimitiveConverter](../../java/rurilib-values/src/main/java/org/openbullet/rurilib/values/PrimitiveConverter.java) | `AsBytes` dla pięciu typów prostych i odczyt z [ByteArrayExtensions](../../RuriLib/Extensions/ByteArrayExtensions.cs) | [Testy](../../java/rurilib-values/src/test/java/org/openbullet/rurilib/values/PrimitiveConverterTest.java) obejmują wartości logiczne, `int`, `long`, `float` i `double`. Odczyt zaczyna się od pierwszego bajtu, ignoruje nadmiar i zgłasza `IllegalArgumentException` przy zbyt krótkim buforze. |
| [Utf8Converter](../../java/rurilib-values/src/main/java/org/openbullet/rurilib/values/Utf8Converter.java) | `StringExtensions.AsBytes` i `ByteArrayExtensions.AsString` | [Testy](../../java/rurilib-values/src/test/java/org/openbullet/rurilib/values/Utf8ConverterTest.java) sprawdzają zachowanie BOM, prawidłowe pary surogatów i zastępowanie błędnych sekwencji znakiem U+FFFD. |
| [StringExtensions](../../java/rurilib-values/src/main/java/org/openbullet/rurilib/values/StringExtensions.java) | Wybrane operacje z [StringExtensions.cs](../../RuriLib/Extensions/StringExtensions.cs) | [Testy](../../java/rurilib-values/src/test/java/org/openbullet/rurilib/values/StringExtensionsTest.java) obejmują dopełnianie, podział na części, końcówki, skracanie tekstu, liczenie wierszy i wystąpień, zamianę sekwencji specjalnych i formatowanie nazw. |

**Kolejność bajtów.** Java jawnie stosuje little-endian, zgodnie z `BitConverter` na maszynach x64. Przykładowo `0x12345678` zapisuje jako `78 56 34 12`. Dane pochodzące z maszyn big-endian wymagają osobnej konwersji. Zapis liczb zmiennoprzecinkowych zachowuje bity ujemnego zera i rozróżnia warianty NaN.

**Granice zgodności tekstu.** Długości i pozycje są wyrażone w jednostkach UTF-16. Podział lub skracanie tekstu może rozdzielić parę surogatów. Metoda `withEnding` pomija dopasowania zaczynające się wewnątrz pary i porównuje dokładne sekwencje znaków. Nie odtwarza reguł językowych .NET dla równoważnych zapisów akcentów. `countOccurrences` odrzuca pusty wzorzec, aby uniknąć nieskończonej pętli. Rozmiary grup muszą być dodatnie.

W jednorazowym porównaniu z .NET 10 wykorzystano 4100 buforów wartości prostych, 1043 teksty i 73 728 buforów UTF-8. Ostatnia grupa obejmowała wszystkie 65 536 par bajtów i 8192 pseudolosowe tablice po 32 bajty. Stałe testy JUnit działają bez instalacji .NET.

### Parsowanie, konwersje i formatowanie liczb

[ScalarParser](../../java/rurilib-values/src/main/java/org/openbullet/rurilib/values/ScalarParser.java) odtwarza parsowanie z [StringExtensions.cs](../../RuriLib/Extensions/StringExtensions.cs) dla `en-US` i `pl-PL`. Metody `parseInt` i `parseLong` przyjmują liczby dziesiętne ze znakiem i bez separatorów grup. Błędna składnia powoduje `NumberFormatException`, a przekroczenie zakresu liczby całkowitej powoduje `ArithmeticException`. Metoda `parseBoolean` rozpoznaje `True` i `False` bez względu na wielkość liter. Dla pozostałych wartości zgłasza `IllegalArgumentException`.

**Uwaga na przecinek.** Metody `parseFloat` i `parseDouble` stosują reguły `InvariantCulture`. Kropka oddziela część ułamkową, a przecinek jest separatorem grup. Dlatego `1,5` daje `15` również przy polskich ustawieniach systemowych. Zapis `(1,234.50)` daje `-1234.5`. Parser nie służy do odczytu lokalnych formatów walut.

[ScalarConverter](../../java/rurilib-values/src/main/java/org/openbullet/rurilib/values/ScalarConverter.java) zachowuje różne reguły [FloatExtensions.cs](../../RuriLib/Extensions/FloatExtensions.cs) i [DoubleExtensions.cs](../../RuriLib/Extensions/DoubleExtensions.cs).

| Operacja | Wynik | Reguła |
|---|---|---|
| `toInt(1.5f)` | `1` | Rzutowanie z `float` odcina ułamek. Dla NaN zwraca zero, a poza zakresem zwraca najbliższą granicę typu. |
| `toInt(1.5d)`, `toInt(2.5d)` | `2`, `2` | Dla `double` remisy rozstrzyga najbliższa wartość parzysta. Konwersja do `long` stosuje tę regułę także dla `float`. Przepełnienie, NaN i nieskończoność powodują `ArithmeticException`. |
| `toBoolean(-1)`, `toBoolean(-1.0)` | `true`, `false` | Dla liczb całkowitych prawdę oznacza każda wartość niezerowa. Dla zmiennoprzecinkowych tylko dokładnie `1`. |
| `format((float) Math.PI)`, `format(Math.PI)` | `3.141593`, `3.14159265358979` | Format źródłowy zachowuje 7 lub 15 cyfr znaczących i najwyżej 81 miejsc po kropce. Może utracić precyzję. Do dokładnego zapisu bitów służy `PrimitiveConverter`. |

W jednorazowym porównaniu z .NET 10 sprawdzono 6027 wartości liczbowych i 2918 tekstów w każdej z dwóch konfiguracji regionalnych. Wyniki i kategorie błędów były zgodne dla tych próbek. Testy regresji w CI znajdują się w [ScalarConverterTest](../../java/rurilib-values/src/test/java/org/openbullet/rurilib/values/ScalarConverterTest.java) i [ScalarParserTest](../../java/rurilib-values/src/test/java/org/openbullet/rurilib/values/ScalarParserTest.java).

### Listy i słowniki tekstowe

[StringCollections](../../java/rurilib-values/src/main/java/org/openbullet/rurilib/values/StringCollections.java) łączy operacje z [ListOfStringsExtensions.cs](../../RuriLib/Extensions/ListOfStringsExtensions.cs) i [DictionaryOfStringsExtensions.cs](../../RuriLib/Extensions/DictionaryOfStringsExtensions.cs). Zwracane kolekcje można modyfikować niezależnie od danych wejściowych.

| Operacja | Reguła |
|---|---|
| Lista → liczba, wartość logiczna lub bajty UTF-8 | Odczytywany jest wyłącznie pierwszy element. Pusta lista daje zero, `false` lub pustą tablicę. Lista z jednym pustym napisem powoduje błąd parsowania liczby lub wartości logicznej. |
| Lista → słownik | `toDictionary` zachowuje kolejność kluczy i przypisuje im puste napisy. Rozróżnia wielkość liter. Duplikat powoduje `IllegalArgumentException`, a klucz `null` powoduje `NullPointerException`. |
| Słownik → lista | `toList` zwraca napisy w postaci `klucz, wartość` w kolejności iteracji mapy. Aby zachować kolejność wstawiania, użyj `LinkedHashMap`. |
| Pojedyncza wartość → kolekcja | Liczby i wartości logiczne korzystają z `ScalarConverter.format`. Dla `byte[]` oryginalny kod zapisuje nazwę typu `System.Byte[]`. Aby uzyskać treść UTF-8, najpierw użyj `Utf8Converter.fromByteArray`. |

Metoda `format` służy do wyświetlania danych. Nie zabezpiecza przecinków ani nawiasów i pokazuje wartość `null` jako pusty napis. Konwersja listy do słownika, a potem z powrotem do listy, zwraca pary z pustymi wartościami. Przykładowo z `["a", "b"]` powstaje `["a, ", "b, "]`.

W Javie zachowanie obiektu tego samego typu wymaga tylko przekazania referencji. Pominięto metody tożsamościowe oraz niedozwolone w C# konwersje słownika na liczby, wartość logiczną i bajty. Sygnatury metod pozwalają wykryć takie wywołania przy kompilacji.

W jednorazowym porównaniu z .NET 10 sprawdzono 2048 list i 2048 słowników dla `en-US` i `pl-PL`. Wyniki oraz kategorie błędów były zgodne dla tych próbek. [StringCollectionsTest](../../java/rurilib-values/src/test/java/org/openbullet/rurilib/values/StringCollectionsTest.java) zawiera stałe testy regresji.

### Czas trwania, nazwy i argumenty tekstowe

Pierwsze funkcje z `OpenBullet2.Core` dotyczą prezentacji danych. Metody przyjmują `Duration` lub `String` i działają niezależnie od bazy danych.

| Wywołanie | Wynik | Reguła |
|---|---|---|
| `DurationExtensions.toReadableString(Duration.ofSeconds(93601))` | `1 day, 2 hours, 1 second` | Pomija składniki zerowe i odrzuca ułamek sekundy w kierunku zera. Zachowuje angielskie etykiety, również w polskiej lokalizacji. |
| `DurationExtensions.toReadableAgeString(Duration.ofDays(183))` | `1` | Dzieli liczbę pełnych dni przez 365,25 i zaokrągla do najbliższego roku. |
| `StringExtensions.beautifyName("ŁÓDŹ--2bar")` | `Łódź  2Bar` | Zamienia każdą jednostkę UTF-16 poza literami i cyframi na osobną spację. Pierwszą literę grupy zapisuje wielką literą. |
| `CommandLineArgumentParser.parseMany("a 'b c'", null, "d")` | `["a", "b c", "d"]` | Dzieli każdy fragment osobno, zachowuje kolejność i pomija fragmenty równe `null`. |

**Granice zgodności.** Formatowanie wymaga zakresu .NET `TimeSpan`. Dla minimalnej wartości `toReadableString` zgłasza `ArithmeticException` z powodu przepełnienia przy obliczaniu wartości bezwzględnej. Zgodnie z C# minus jedna sekunda daje `-1 seconds`, a wiek dla minus jednego dnia to `-0`. Formatowanie nazw korzysta z prostych reguł znakowych JDK sprawdzonych dla polskiego i angielskiego. Inne kultury i wersje Unicode mogą dawać różne wyniki.

Parser obsługuje pojedyncze i podwójne cudzysłowy. W cytowanym fragmencie ukośnik odwrotny pozwala wstawić aktywny znak cytowania lub drugi ukośnik odwrotny. Puste cudzysłowy dają pusty argument. Niedomknięty cytat kończy się wraz z fragmentem. Parser wyłącznie dzieli tekst.

W jednorazowym porównaniu z .NET 10 dla każdej z lokalizacji `pl-PL` i `en-US` sprawdzono 3008 czasów trwania, 2009 nazw oraz 2000 zestawów fragmentów tekstu. Wszystkie 14 034 przypadki dały zgodne wyniki.

### Konwersje dynamiczne

[DynamicConverter](../../java/rurilib-values/src/main/java/org/openbullet/rurilib/values/DynamicConverter.java) obsługuje `Boolean`, `Integer`, `Long`, `Float`, `Double`, `String`, `byte[]`, listy napisów i mapy napisów. Przykładowo `toInt(1.5f)` zwraca 1, a `toInt(1.5d)` zwraca 2. Przekazanie `null`, nieobsługiwanego typu lub mapy do konwersji liczbowej powoduje `IllegalArgumentException`.

Konwersja na ten sam typ kolekcji zwraca oryginał. Zmiany pozostają widoczne przez obie referencje. Java usuwa parametry typów generycznych, więc moduł sprawdza wszystkie bieżące elementy. Pusta kolekcja przechodzi tę kontrolę niezależnie od deklaracji. Wywołujący musi zapewnić, że kolekcja pozostanie tekstowa. W jednorazowym porównaniu dla dziewięciu typów wejściowych formatowanie oraz konwersje na listę i klucze słownika dały wyniki zgodne z .NET 10.

### Głębokie kopiowanie obiektów

[Cloner.clone](../../java/rurilib-values/src/main/java/org/openbullet/rurilib/values/Cloner.java) odpowiada metodzie [Cloner.Clone](../../RuriLib/Helpers/Cloner.cs) dla zaufanych obiektów danych. Java odtwarza obiekty na podstawie ich rzeczywistych typów w pamięci. Nie tworzy pośredniego JSON i nie odczytuje nazw klas z danych.

```java
record Report(String name, List<byte[]> pages) {}
var original = new Report("raport", List.of(new byte[]{1, 2}));
var copy = Cloner.clone(original);
copy.pages().getFirst()[0] = 9;
// original.pages().getFirst()[0] nadal ma wartość 1
var deferred = CollectionExtensions.copyElements(List.of(original), Cloner::clone);
```

- **Obiekty.** Rekordy są odtwarzane przez akcesory i konstruktor kanoniczny. Zwykłe klasy danych wymagają konstruktora bez argumentów i zapisywalnych pól instancji dostępnych przez refleksję. Kopiowane są także pola prywatne, odziedziczone i `transient`. Pola statyczne są pomijane. Pola instancji `final` i syntetyczne powodują błąd. Konstruktory i akcesory powinny być pozbawione efektów ubocznych.
- **Kontenery.** Obsługiwane są tablice, `ArrayList`, `LinkedList`, `HashMap`, `LinkedHashMap` oraz kolekcje tworzone przez `List.of` i `Map.of`. Klucze map muszą być napisami. Każde wystąpienie tego samego obiektu modyfikowalnego otrzymuje osobną kopię. Napisy, opakowane typy proste, `BigDecimal`, `BigInteger`, `Instant`, `UUID` i stałe wyliczeniowe są współdzielone.
- **Błędy.** Metoda zachowuje zagnieżdżone wartości `null`. Odrzuca `null` na wejściu, cykle, ponad 64 poziomy obiektów złożonych oraz niewspierane typy przez `IllegalArgumentException`. Dla innych modeli można przekazać własną funkcję kopiującą do metod kolekcji.

[ClonerTest](../../java/rurilib-values/src/test/java/org/openbullet/rurilib/values/ClonerTest.java) obejmuje przypadek z [ClonerTests.cs](../../RuriLib.Tests/Helpers/ClonerTests.cs). Na .NET 10 z Newtonsoft.Json 13.0.4 sprawdzono też odrzucanie pustego korzenia i cyklu, powtórzone referencje z elementem `null` oraz słownik z tablicą bajtów. Wszystkie pięć testów przeszło.

### Iteratory, kopiowanie i tasowanie kolekcji

[CollectionExtensions](../../java/rurilib-values/src/main/java/org/openbullet/rurilib/values/CollectionExtensions.java) rozróżnia jednorazowe przejście po iteratorze, kopiowanie przy odczycie oraz natychmiastową kopię kolekcji.

| Źródło | API w Javie | Zachowanie |
|---|---|---|
| [EnumeratorExtensions.cs](../../RuriLib/Extensions/EnumeratorExtensions.cs) | `toIterable(cursor)` | Wszystkie przejścia współdzielą pozycję przekazanego iteratora. Po przerwaniu pętli następna zacznie się od kolejnego elementu. Po wyczerpaniu iteratora wynik pozostaje pusty. |
| [IEnumerableExtensions.cs](../../RuriLib/Extensions/IEnumerableExtensions.cs) | `copyElements(source, copier)` | Kopia powstaje przy `next()`. Każde przejście pobiera iterator ze źródła. Gdy źródłem jest lista, ponowne przejście kopiuje jej aktualną zawartość. Wartości `null` pozostają na swoich pozycjach. |
| Kopie list i słowników | `copyList`, `copyDictionary` | Metody od razu tworzą modyfikowalne kolekcje w kolejności odczytu. Słownik zachowuje klucze tekstowe. Funkcja kopiująca działa oddzielnie dla każdego wystąpienia wartości. |
| [IListExtensions.cs](../../RuriLib/Extensions/IListExtensions.cs) | `shuffle(list)`, `shuffle(list, generator)` | Tasowanie zmienia kolejność elementów w przekazanej liście. Opcjonalny `RandomGenerator` pozwala kontrolować losowanie. To samo ziarno w Javie i .NET nie gwarantuje tej samej kolejności. |

**Głębokość kopii określa wywołujący.** C# kopiuje elementy przez serializację JSON. Java przyjmuje funkcję kopiującą, dzięki czemu moduł pozostaje zależny wyłącznie od `java.base`. Dla elementów modyfikowalnych trzeba skopiować także ich zagnieżdżone dane. Użycie `UnaryOperator.identity()` zachowuje referencje do elementów.

```java
var source = new ArrayList<>(List.of(new byte[]{1, 2}));
var snapshot = CollectionExtensions.copyList(source, byte[]::clone);
var deferred = CollectionExtensions.copyElements(source, byte[]::clone);
source.getFirst()[0] = 9;
// snapshot.getFirst()[0] ma wartość 1
// deferred.iterator().next()[0] ma wartość 9
```

W jednorazowym porównaniu z .NET 10 sprawdzono 1024 scenariusze, w tym częściowe zużycie iteratora, zmiany zagnieżdżonych list i ponowną iterację. Dla tasowania Java odtworzyła indeksy wylosowane przez C#. Wyniki były zgodne dla tych próbek. Stałe testy zawiera [CollectionExtensionsTest](../../java/rurilib-values/src/test/java/org/openbullet/rurilib/values/CollectionExtensionsTest.java).

### Lokalne nazwy plików i ścieżki

Implementacja przenosi operacje z [StringExtensions.cs](../../RuriLib/Extensions/StringExtensions.cs) i [FileUtils.cs](../../RuriLib/Functions/Files/FileUtils.cs) do [StringExtensions](../../java/rurilib-values/src/main/java/org/openbullet/rurilib/values/StringExtensions.java) i [FileUtils](../../java/rurilib-values/src/main/java/org/openbullet/rurilib/values/FileUtils.java).

| Metoda | Zachowanie |
|---|---|
| `replaceInvalidFileNameChars`, `toValidFileName` | Zastępują grupy niedozwolonych znaków i końcowe kropki. Lista znaków zależy od systemu. Pierwsza metoda traktuje zamiennik dosłownie, druga dodatkowo przycina białe znaki. Wynik może być pusty albo zastrzeżony przez system. |
| `isSubPathOf` | Porównuje całe segmenty ścieżek po normalizacji. Uznaje oba rodzaje separatorów, uwzględnia sam katalog bazowy i stosuje reguły wielkości liter systemu. Nie odczytuje systemu plików. |
| `throwIfNotInCwd` | Sprawdza położenie względem bieżącego katalogu. Dodatkowo rozwiązuje dowiązania istniejącej części ścieżki przed normalizacją i po niej. |
| `getFirstAvailableFileName` | Proponuje pierwszą wolną nazwę, dodając numer przed ostatnim rozszerzeniem. Katalog i niedziałające dowiązanie również zajmują nazwę. Przy zapisie użyj `CREATE_NEW`, ponieważ sama propozycja nie rezerwuje pliku. |
| `createPath` | Tworzy brakujące katalogi nadrzędne. Pozostawia plik docelowy bez zmian. |
| `FileUtils.countLines` | Czyta strumieniowo UTF-8 lub plik z BOM w UTF-8, UTF-16 albo UTF-32. Rozpoznaje CR, LF i CRLF. Dla pustego pliku zwraca zero. Końcowy separator kończy wiersz bez dodawania kolejnego. |

Wywołanie `throwIfNotInCwd` sprawdza stan systemu plików w chwili odczytu. Między sprawdzeniem a otwarciem pliku ścieżka może się zmienić. Pozostałe metody nie wywołują tej kontroli automatycznie.

W jednorazowym porównaniu z .NET 10 na Linuksie uzyskano zgodność dla 2048 nazw, 2048 ścieżek, 40 przypadków wyboru wolnej nazwy i 256 plików tekstowych. [FileUtilsTest](../../java/rurilib-values/src/test/java/org/openbullet/rurilib/values/FileUtilsTest.java) obejmuje też różnice platformowe, kolizje z katalogami oraz CRLF na granicy bufora.

### Współbieżny dostęp do plików lokalnych

[FileLocker](../../java/rurilib-values/src/main/java/org/openbullet/rurilib/values/FileLocker.java) zachowuje regułę z [FileLocker.cs](../../RuriLib/Functions/Files/FileLocker.cs). Tylko jedna operacja na danej ścieżce może trwać w tym samym czasie. Dotyczy to również dwóch odczytów. Różne ścieżki mają niezależne blokady.

```java
Path file = Path.of("report.txt");
var handle = FileLocker.getHandle(file);
try (var lease = handle.enterWriteLock()) {
    Files.writeString(file, "gotowe");
}
try (var lease = handle.enterReadLock()) {
    String report = Files.readString(file);
}
```

Wszystkie współpracujące wątki muszą korzystać z tej samej klasy w JVM. Kluczem jest bezwzględna ścieżka po normalizacji leksykalnej. Na przykład `./report.txt` i `report.txt` współdzielą blokadę. Dowiązania i inne nazwy tego samego pliku mogą mieć różne klucze. Mechanizm nie koordynuje innych procesów. Samo wywołanie `getHandle` nie tworzy ani nie otwiera pliku.

[KeyedLocker<K>](../../java/rurilib-values/src/main/java/org/openbullet/rurilib/values/KeyedLocker.java) odpowiada za blokady w obrębie jednej instancji. Dla pary klasa–metoda użyj `KeyedLocker.methodKey(Example.class, "save")` jako tekstowego klucza. Odpowiednik [AsyncLocker.cs](../../RuriLib/Helpers/AsyncLocker.cs) czeka na dostęp w wątku wywołującym, również wirtualnym. Przerwanie oczekiwania zgłasza `InterruptedException`. Blokady są nierekurencyjne. Przy operacji odczyt–modyfikacja–zapis należy od początku użyć jednej blokady zapisu.

Blokadę zwalnia `close()` na obiekcie otrzymanym przy jej pobraniu. Konstrukcja `try-with-resources` wywołuje ją również po wyjątku. Ponowne zamknięcie tego samego obiektu jest bezpieczne. Ostatni właściciel lub oczekujący usuwa wpis z rejestru aktywnych kluczy.

[FileLockerTest](../../java/rurilib-values/src/test/java/org/openbullet/rurilib/values/FileLockerTest.java) i [KeyedLockerTest](../../java/rurilib-values/src/test/java/org/openbullet/rurilib/values/KeyedLockerTest.java) sprawdzają m.in. przerwania, ponowne zamknięcie oraz 64 równoczesne aktualizacje pliku. W jednorazowej próbie na Linuksie 160 wątków wirtualnych wykonało 100 000 operacji na 13 kluczach bez nakładania się sekcji krytycznych dla tej samej ścieżki.

### Ustawienia wyglądu z Core i Web

[CustomizationSettings](../../java/openbullet-settings/src/main/java/org/openbullet/settings/CustomizationSettings.java) przetwarza tekst dokumentu `OpenBulletSettings.json` w pamięci. Kod wywołujący odpowiada za uprawnienia i wybór widoku. Do obsługi plików służy opisana poniżej klasa `CustomizationStore`. Pozostałe sekcje dokumentu mogą zawierać dane prywatne. Do odpowiedzi HTTP używaj wyłącznie odpowiedniego widoku.

| Źródło C# | Metody Javy | Zakres |
|---|---|---|
| [CustomizationSettings](../../OpenBullet2.Core/Models/Settings/CustomizationSettings.cs) | `fromDocument`, `sectionJson` | 24 pola lokalne w PascalCase. Brakujące wartości otrzymują domyślne ustawienia C#. Dodatkowe pola pozostają w sekcji lokalnej. |
| [OBCustomizationSettingsDto](../../OpenBullet2.Web/Dtos/Settings/OBCustomizationSettingsDto.cs) | `webJson` | Wyłącznie `theme`, `monacoTheme`, `wordWrap` i `playSoundOnHit`. |
| [SafeOBCustomizationSettingsDto](../../OpenBullet2.Web/Dtos/Settings/SafeOpenBulletSettingsDto.cs) | `limitedWebJson` | Wyłącznie `playSoundOnHit` i `wordWrap`. |

```java
String updated = CustomizationSettings.updateDocument("{}", """
        {"theme":"Łąka","wordWrap":true}
        """);
var settings = CustomizationSettings.fromDocument(updated);
String limited = settings.limitedWebJson();
```

`updateDocument` przyjmuje częściową zmianę czterech dozwolonych pól i zwraca cały dokument lokalny. Pola pominięte w zmianie zachowują poprzednie wartości. Wymagany jest standardowy JSON z unikalnymi kluczami. Zapis może zmienić formatowanie. Java odrzuca błędną wielkość liter znanych nazw lokalnych, niedozwolone pola zmiany, niezgodne typy oraz przezroczystość poza zakresem 0–100. To dodatkowa walidacja względem prostych właściwości C#. Błąd danych powoduje `IllegalArgumentException`.

[Trzy zestawy referencyjne](../../java/openbullet-settings/src/test/resources/appearance.json) powstały na .NET 10 z modelu Core i dwóch klas DTO. Do lokalnej serializacji użyto Newtonsoft.Json 13.0.4, a do widoków System.Text.Json z ustawieniami Web. [Testy](../../java/openbullet-settings/src/test/java/org/openbullet/settings/CustomizationSettingsTest.java) porównują strukturę JSON, w tym dokładne zestawy kluczy. Dodatkowo w jednorazowej próbie połączono trzy dokumenty z trzema zestawami zmian. Po odczycie w .NET wszystkie 216 porównań pól dało zgodne wyniki.

Po kompilacji można sprawdzić odwołania do metod modułu poleceniem `java tools/AuditApi.java openbullet-settings` w katalogu `java`. Bez argumentu narzędzie sprawdza `rurilib-values`.

### Trwały zapis i cofanie zmian wyglądu

[CustomizationStore](../../java/openbullet-settings/src/main/java/org/openbullet/settings/CustomizationStore.java) obsługuje część funkcji [OpenBulletSettingsService](../../OpenBullet2.Core/Services/OpenBulletSettingsService.cs) dotyczącą wyglądu. Konstruktor przyjmuje zaufany katalog aplikacji. Poniższe wywołania wymagają obsługi `IOException`.

```java
var store = new CustomizationStore(Path.of("preferences"));
var before = store.load();
var after = store.update("""
        {"theme":"Łąka","wordWrap":true}
        """);
var restored = store.restore();
```

- `load()` czyta `OpenBulletSettings.json` w UTF-8. Gdy pliku brakuje, zwraca ustawienia domyślne bez zapisu.
- `update(patch)` ponownie czyta dokument i zmienia wyłącznie pola widoku przeglądarkowego. Przed zmianą zachowuje jedną poprzednią wersję tych czterech pól w `CustomizationSettings.web.bak.json`. Powtórzenie tej samej zmiany pozostawia oba pliki bez zmian.
- `restore()` nakłada wszystkie cztery wartości z kopii na bieżący dokument. Zachowuje późniejsze ustawienia pulpitu oraz pozostałe sekcje. Kopia pozostaje dostępna. Po usunięciu dokumentu można odtworzyć jedynie zapisane preferencje wyglądu. Jeśli odpowiadają wartościom domyślnym, plik pozostaje nieutworzony.

**Ochrona przed utratą danych.** Uszkodzony dokument, powtórzone klucze lub niekompletna kopia przy przywracaniu powodują błąd. Metody odmawiają pracy na dowiązaniach symbolicznych plików docelowych. Aplikacja powinna mieć własny katalog z ograniczonym dostępem. Podmiana pliku może zmienić jego uprawnienia.

**Granice gwarancji.** Instancje korzystające z tej samej klasy w JVM wykonują operacje kolejno. Inne procesy wymagają osobnej koordynacji. Przed zapisem program przygotowuje pliki tymczasowe w tym samym katalogu i wywołuje `force(true)`. System plików musi obsługiwać podmianę atomową. Kopia i dokument są podmieniane oddzielnie, w tej kolejności. Jeśli druga operacja się nie powiedzie, dokument nadal zawiera dotychczasowe dane, a kopia może już zawierać te same preferencje. Pełne odtworzenie pozostałych sekcji wymaga niezależnej kopii całego dokumentu.

[Testy zapisu](../../java/openbullet-settings/src/test/java/org/openbullet/settings/CustomizationStoreTest.java) korzystają wyłącznie z katalogów tymczasowych. Obejmują awarię podmiany kopii, niepoprawne kodowanie, odczyt po ponownym otwarciu, równoczesne zmiany i wielokrotne przywracanie.

### Szyfrowane cofanie zmian wyglądu

`CustomizationStore.updateEncrypted(webPatch, passphrase)` przed zmianą zapisuje poprzednie wartości `theme`, `monacoTheme`, `wordWrap` i `playSoundOnHit` w pliku `CustomizationSettings.web.bak.json.enc`. Plik zawiera nazwę motywu. Arkusze CSS wymagają [osobnej kopii](MODELE.md#szyfrowana-kopia-motywów).

```java
var appearance = new CustomizationStore(directory);
try {
    appearance.updateEncrypted("""
            {"theme":"Łąka","wordWrap":true}
            """, passphrase);
    appearance.verifyEncrypted(passphrase);
} finally {
    java.util.Arrays.fill(passphrase, '\0');
}
```

- `verifyEncrypted` sprawdza uwierzytelnienie, kompletność i typy czterech pól bez zmiany dokumentu. Przed zastąpieniem istniejącej kopii metoda `updateEncrypted` wykonuje tę samą kontrolę. Powtórzenie zmiany bez wpływu na wartości pomija zapis i weryfikację.
- `restoreEncrypted(passphrase)` przywraca tylko te cztery pola i zachowuje późniejsze ustawienia pulpitu, język i ostrzeżenia. Usunięcie dokumentu oznacza utratę pól spoza tej kopii. Do odzyskania całego dokumentu użyj [pełnej kopii](#pełna-kopia-lokalnego-dokumentu).
- Aktywny dokument pozostaje jawny. Metody szyfrowane pozostawiają wcześniejszą kopię jawną bez zmian i nie sięgają po nią po błędzie. Podmiana kopii i dokumentu to dwie osobne operacje. Używaj prywatnego katalogu i koordynuj zapisy innych procesów.
- Uwierzytelniony nagłówek `OBA` w wersji 1 odróżnia kopię wyglądu od kopii preferencji `OBP` i całego dokumentu `OBS`. Wszystkie trzy formaty stosują AES-256-GCM i te same parametry PBKDF2. [Testy](../../java/openbullet-settings/src/test/java/org/openbullet/settings/EncryptedAppearanceTest.java) obejmują podmianę typu kopii, błędne hasło, uszkodzony plik i odtwarzanie po kolejnych zmianach.

### Wspólna usługa ustawień

[OpenBulletSettingsService](../../java/openbullet-settings/src/main/java/org/openbullet/settings/OpenBulletSettingsService.java) łączy odczyt ustawień, edycję preferencji i wyglądu oraz obsługę motywów CSS w jednym zaufanym katalogu. Host przekazuje katalog roboczy i wartość `Settings.UserDataFolder` po zastosowaniu nadpisań konfiguracji. Przykład wymaga obsługi `IOException`.

```java
var paths = new UserDataDirectoryProvider(workDir, new UserDataSettingsOptions(userDataFolder));
var settings = new OpenBulletSettingsService(paths);
var before = settings.load();
settings.updatePreferences("""
        {"Culture":"pl-PL","UpdateChannel":1}
        """);
var after = settings.load();
var preferences = after.localPreferences();
String limited = after.limitedWebJson();
String appearance = after.customizationWebJson();
```

Każde `load()` zwraca osobny stan z chwili odczytu. Wcześniejszy obiekt `before` zachowuje poprzednie wartości. Do klienta Web przekazuj tylko odpowiedni widok JSON. Obiekt `SettingsMigration` przechowuje także pełny lokalny dokument na potrzeby `publish`.

Gdy brak pliku, usługa zwraca domyślne ustawienia interfejsu w pamięci. Pierwsza rzeczywista zmiana tworzy katalog, częściowy dokument i kopię zmienianej grupy ustawień. Usługa nie inicjuje danych administratora ani sekcji zabezpieczeń. Istniejący dokument musi zawierać `GeneralSettings` lub `CustomizationSettings`. Wadliwy JSON lub niepoprawne obsługiwane pola blokują zapis i przywracanie.

`restorePreferences()` przywraca ostatnią jawną kopię. Metody `updatePreferencesEncrypted`, `verifyPreferencesEncrypted` i `restorePreferencesEncrypted` korzystają z oddzielnej zaszyfrowanej kopii i przyjmują hasło jako ostatni argument typu `char[]`. Aktywny plik pozostaje jawny. Za wyczyszczenie hasła odpowiada wywołujący. [Testy usługi](../../java/openbullet-settings/src/test/java/org/openbullet/settings/OpenBulletSettingsServiceTest.java) obejmują też równoczesne zmiany w jednej JVM. Zapisy z innych procesów wymagają osobnej koordynacji.

#### Wygląd i motywy CSS

`updateAppearance` przyjmuje częściowy JSON z polami `theme`, `monacoTheme`, `wordWrap` i `playSoundOnHit`. Przed zmianą lub przywróceniem wyglądu usługa sprawdza także obsługiwane pola `GeneralSettings`. Zwykłe cofnięcie przez `restoreAppearance()` i operacje `updateAppearanceEncrypted`, `verifyAppearanceEncrypted`, `restoreAppearanceEncrypted` korzystają z kopii wyglądu niezależnych od kopii lokalnych preferencji. Cofnięcie wyboru motywu zachowuje treść arkuszy CSS.

Przykład zakłada istniejący podkatalog `Themes` oraz tablicę bajtów `css` z zaufanego źródła.

```java
var themes = settings.themes();
themes.save("Łąka", css);
String names = themes.webJson();
settings.updateAppearance("""
        {"theme":"Łąka","wordWrap":true}
        """);
var status = settings.themeSelection();
byte[] currentCss = settings.selectedThemeCss();
```

`themes()` otwiera [ThemeStore](../../java/openbullet-settings/src/main/java/org/openbullet/settings/ThemeStore.java) dopiero na żądanie. Brak katalogu powoduje `IOException` przy dostępie do motywów. Odczyt i edycja JSON działają również bez tego katalogu. Zapis CSS i zmiana wyboru są oddzielnymi operacjami.

`themeSelection()` rozróżnia zgodność nazwy, różnicę wielkości liter, brak pliku i brak wyboru. `selectedThemeCss()` odczytuje bieżący wybór i arkusz pod wspólną blokadą JVM. Dla pustej nazwy lub brakującego pliku zwraca pustą tablicę. Przy różnicy wielkości liter odczyt zależy od systemu plików. [Testy integracyjne](../../java/openbullet-settings/src/test/java/org/openbullet/settings/SettingsAppearanceTest.java) obejmują też odmowę dostępu przez nieprawidłową nazwę i równoległą edycję obu grup ustawień.

### Zapis języka, ostrzeżeń i kanału aktualizacji

[LocalPreferencesStore](../../java/openbullet-settings/src/main/java/org/openbullet/settings/LocalPreferencesStore.java) odczytuje i aktualizuje cztery pola w sekcji `GeneralSettings` pliku `OpenBulletSettings.json`. Używa tych samych reguł typów i wartości domyślnych co `SettingsMigration.localPreferences()`.

```java
var local = new LocalPreferencesStore(Path.of("preferences"));
var before = local.load();
var after = local.update("""
        {"Culture":"pl-PL","WarnConfigNotSaved":true,"UpdateChannel":1}
        """);
var restored = local.restore();
```

- `load()` zwraca wartości domyślne dla brakujących pól. Sam odczyt nie tworzy plików.
- `update(patch)` przyjmuje dowolny podzbiór kluczy `Culture`, `WarnConfigNotSaved`, `WarnDangerousConfig` i `UpdateChannel` z dokładnie taką pisownią. Pominięte pola pozostają bez zmian. Jeśli wartości są już zgodne, metoda pomija zapis i zachowuje ostatnią kopię.
- Przed zmianą metoda zapisuje cztery poprzednie wartości w jawnym pliku `LocalPreferences.bak.json`. Oba tryby przywracania akceptują też wcześniejsze kopie z dokładnie trzema polami, które pozostawiają bieżący kanał bez zmian. Starsze wersje Javy odrzucą nową czteropolową kopię.
- Edycja `UpdateChannel` dopuszcza kody 0 (Release), 1 (Staging) i 2 (Disabled). Brak pola oznacza Release. Nieznany kod Int32 odczytany z pliku pozostaje zachowany przy zmianie innych pól i można go odzyskać z kopii.

Oba mechanizmy edycji korzystają ze wspólnej blokady w obrębie JVM i osobnych kopii. Każdy plik jest podmieniany atomowo. Awaria pomiędzy zapisami może pozostawić nową kopię i stary dokument. Używaj prywatnego katalogu i koordynuj zapisy innych procesów. [Testy](../../java/openbullet-settings/src/test/java/org/openbullet/settings/LocalPreferencesStoreTest.java) obejmują równoczesną edycję, błędy zapisu i przywracanie po usunięciu dokumentu.

### Szyfrowane cofanie zmian preferencji

`LocalPreferencesStore.updateEncrypted(patch, passphrase)` zapisuje cztery poprzednie wartości w `LocalPreferences.bak.json.enc`. Poniższy przykład zakłada, że aplikacja przekazała hasło jako `char[]`. Po zmianie sprawdza kopię bez przywracania.

```java
var local = new LocalPreferencesStore(directory);
try {
    local.updateEncrypted("""
            {"Culture":"pl-PL"}
            """, passphrase);
    local.verifyEncrypted(passphrase);
} finally {
    java.util.Arrays.fill(passphrase, '\0');
}
```

- Przed zastąpieniem istniejącej kopii metoda sprawdza jej autentyczność i kompletność. Uszkodzenie pliku lub błędne hasło zatrzymuje zmianę. Gdy wartości pozostają takie same, metoda pomija zapis i weryfikację. Do niezależnej kontroli służy `verifyEncrypted`.
- `restoreEncrypted(passphrase)` przywraca język, oba ostrzeżenia i kanał, jeśli kopia go zawiera. Zachowuje pozostałe ustawienia i kopię. Przy błędzie metoda nie sięga po kopię jawną.
- Aktywny dokument pozostaje jawny. Metody szyfrowane nie tworzą ani nie usuwają wcześniejszego pliku `LocalPreferences.bak.json`. Każdy tryb ma osobną historię jednej zmiany. Podmiana kopii i dokumentu odbywa się w dwóch krokach, tak samo jak przy jawnym zapisie.
- [SettingsCipher](../../java/openbullet-settings/src/main/java/org/openbullet/settings/SettingsCipher.java) używa tego samego formatu AES-256-GCM i parametrów PBKDF2 co pełna kopia. Uwierzytelniony nagłówek `OBP` w wersji 1 odróżnia kopię preferencji od pełnego dokumentu `OBS`. [Testy](../../java/openbullet-settings/src/test/java/org/openbullet/settings/EncryptedPreferencesTest.java) obejmują zamianę plików obu typów, nieprawidłowe hasło, uszkodzenia i przywracanie po zmianie wyglądu.

### Pełna kopia lokalnego dokumentu

[SettingsBackup](../../java/openbullet-settings/src/main/java/org/openbullet/settings/SettingsBackup.java) przechowuje jedną szyfrowaną kopię `OpenBulletSettings.json` w pliku `OpenBulletSettings.json.enc` w tym samym katalogu. Kopię tworzy wywołanie `save`. Edycja motywu nie zmienia tej kopii. Utrata katalogu oznacza utratę obu plików, dlatego przed migracją warto przenieść dodatkowy egzemplarz zweryfikowanej kopii na oddzielny nośnik.

| Operacja | Skutek |
|---|---|
| `save(passphrase)` | Zastępuje poprzednią kopię po odczytaniu i sprawdzeniu istniejącego dokumentu. Zachowuje oryginalne bajty UTF-8, również formatowanie i nieznane sekcje. |
| `verify(passphrase)` | Sprawdza hasło, integralność, składnię JSON i ustawienia wyglądu bez zapisu. Nie sprawdza reguł biznesowych innych sekcji. |
| `restore(passphrase)` | Po tych samych kontrolach atomowo zastępuje **cały** dokument. Działa również po usunięciu lub uszkodzeniu dokumentu. Późniejsze zmiany we wszystkich sekcjach zostaną utracone. |

Przywrócenie wymaga osobnego wywołania. Aby cofnąć tylko cztery preferencje przeglądarkowe, użyj `CustomizationStore.restore()`. Pełna kopia nie zawiera bazy danych, plików wskazanych przez ścieżki ani oddzielnej kopii preferencji przeglądarkowych. Odtworzony dokument pozostaje zwykłym lokalnym JSON. Obie klasy współdzielą blokadę w JVM i mechanizm atomowej podmiany pliku.

Przekaż silne hasło jako `char[]` z zaufanego źródła i wyczyść tablicę po użyciu. Przechowuj hasło oddzielnie. Moduł nie zapisuje go i nie oferuje odzyskiwania hasła. Metody mogą zgłosić `IOException`, `GeneralSecurityException` lub `IllegalArgumentException`. Błąd uwierzytelnienia może oznaczać błędne hasło albo naruszenie integralności kopii.

**Format wersji 1.** Nagłówek zawiera trzy bajty ASCII `OBS`, bajt wersji `01`, 16 losowych bajtów soli i 12 losowych bajtów nonce. PBKDF2-HMAC-SHA256 z 600 000 iteracji wyprowadza klucz 256-bitowy. AES-GCM uwierzytelnia cały nagłówek jako AAD. Po nagłówku następują szyfrogram i 16-bajtowy znacznik. To format modułu Java. [Testy](../../java/openbullet-settings/src/test/java/org/openbullet/settings/SettingsBackupTest.java) obejmują stałą próbkę wygenerowaną niezależnie w .NET 10. W osobnej próbie sprawdzono też odczyt kopii z Javy przez program testowy .NET 10.

### Testy odzyskiwania SQLite po awarii

[DatabaseRecoveryTest](../../java/openbullet-database/src/test/java/org/openbullet/database/DatabaseRecoveryTest.java) tworzy prywatną bazę tymczasową z 200 rekordami, indeksem i kluczem obcym. [CrashWriter](../../java/openbullet-database/src/test/java/org/openbullet/database/CrashWriter.java) działa w osobnej JVM w katalogu testu. Zatrzymuje własny proces przez `Runtime.halt`, bez zamykania zasobów przez Javę. Proces nadrzędny sprawdza kod zakończenia i stan plików dziennika. Próby dotyczą awarii procesu. Nie symulują utraty zasilania ani awarii sprzętu.

| Scenariusz | Warunek zaliczenia |
|---|---|
| Przerwanie zapisu przed zatwierdzeniem w trybie DELETE | Zmieniły się strony w głównym pliku. Po odtworzeniu z dziennika pozostaje 200 pierwotnych rekordów. |
| Przerwanie zapisu przed zatwierdzeniem w trybie WAL | Plik WAL zawiera dane, ale po otwarciu widocznych jest tylko 200 pierwotnych rekordów. |
| Zakończenie procesu po zatwierdzeniu w WAL | Główny plik pozostał identyczny. SQLite odczytuje z WAL wszystkie 201 zmienionych lub dodanych rekordów. |
| Ucięcie połowy pliku albo uszkodzenie strony indeksu | W obu próbach odtworzenie z uszkodzonej kopii o zgodnej sumie SHA-256 zostaje odrzucone. Poprawna kopia przywraca dane i schemat, a uszkodzony plik pozostaje zachowany oddzielnie. |

Po przerwaniu transakcji test sprawdza odmowę podmiany pliku z aktywnym dziennikiem. Otwiera bazę do odczytu i zapisu, aby SQLite mogło przeprowadzić odzyskiwanie. Nie usuwa ręcznie plików dziennika. Każda próba sprawdza `integrity_check`, `foreign_key_check`, identyfikatory, wersje i zawartość binarną rekordów, a następnie trwałość kolejnego zapisu po ponownym otwarciu.

Uruchomienie samych testów awarii z katalogu `java` wymaga JDK 27 i możliwości uruchomienia procesu potomnego.

```sh
./mvnw -B -pl openbullet-database -Dtest=DatabaseRecoveryTest test
```

### Kopie zapasowe i odtwarzanie SQLite

[DatabaseBackup](../../java/openbullet-database/src/main/java/org/openbullet/database/DatabaseBackup.java) obsługuje lokalne bazy SQLite. [ApplicationDbContextFactory](../../OpenBullet2.Core/ApplicationDbContextFactory.cs) wskazuje `UserData/OpenBullet.db`. W działającej instalacji należy użyć ścieżki z jej konfiguracji. Moduł jest biblioteką Javy. Nie uruchamia automatycznych kopii ani migracji schematu.

#### Kontrola schematu przed odtworzeniem

Dla znanej wersji aplikacji przygotuj wzorzec z zamkniętej, sprawdzonej bazy referencyjnej tej wersji. Przechowuj go oddzielnie od kopii. Użycie samej przywracanej kopii jako wzorca uniemożliwi wykrycie pomyłki. [DatabaseSchema](../../java/openbullet-database/src/main/java/org/openbullet/database/DatabaseSchema.java) zawiera cztery elementy.

| Element | Co jest porównywane |
|---|---|
| `applicationId` | Wartość SQLite `PRAGMA application_id`. Może być zerowa. |
| `userVersion` | Wartość `PRAGMA user_version` ustawiana przez aplikację. |
| `migrations` | Posortowana lista identyfikatorów `MigrationId` z tabeli `__EFMigrationsHistory`, o ile istnieje. Zmiana samego `ProductVersion` nie zmienia listy. |
| `ddlSha256` | SHA-256 definicji tabel, indeksów, widoków i wyzwalaczy w `sqlite_schema`. Pomijane są obiekty wewnętrzne `sqlite_*`, numery stron i dane użytkownika. |

```java
DatabaseSchema expected = DatabaseBackup.inspectSchema(reference);
Optional<Path> previous = DatabaseBackup.restoreEncrypted(archive, password, database, expected);
```

Dla zwykłej kopii użyj `DatabaseBackup.restore(snapshot, digest, database, expected)`. W obu wariantach niezgodność powoduje `SQLException` przed utworzeniem pliku powrotnego i przed podmianą bazy. Metody trzyargumentowe zachowują dotychczasowe działanie bez wzorca. Kontrola jest opcjonalna i nie aktualizuje schematu.

Porównanie wymaga identycznego tekstu SQL zapisanego przez SQLite. Różnice w zapisie równoważnych definicji mogą zatrzymać odtwarzanie. Zgodność schematu nie identyfikuje konkretnej instalacji ani daty kopii. Sprawdź również sumę pliku z zaufanego rejestru. [Testy](../../java/openbullet-database/src/test/java/org/openbullet/database/DatabaseSchemaTest.java) obejmują m.in. niezależny skrót z Pythona, zmianę historii migracji i stabilność wzorca po `ANALYZE` i `VACUUM`.

#### Migracja schematu na osobnej kopii

[DatabaseMigration](../../java/openbullet-database/src/main/java/org/openbullet/database/DatabaseMigration.java) wykonuje plan dostarczony przez aplikację. Każdy krok zawiera wzorce schematu przed zmianą i po niej oraz listę pojedynczych poleceń SQL. Przygotuj wzorce z zaufanych baz referencyjnych danej wersji. Przykład dotyczy syntetycznej tabeli preferencji z testów. Ustawienia wyglądu aplikacji nadal są przechowywane w JSON.

```java
var before = DatabaseBackup.inspectSchema(referenceV1);
var after = DatabaseBackup.inspectSchema(referenceV2);
var step = new DatabaseMigration.Step(before, after, List.of(
        "ALTER TABLE preferences ADD COLUMN wrap INTEGER NOT NULL DEFAULT 0",
        "UPDATE preferences SET wrap=1 WHERE theme='Łąka'"));
var plan = new DatabaseMigration(List.of(step));
String digest = plan.migrate(source, destination);
DatabaseBackup.verify(destination, digest);
```

- **Zakres.** Używaj tylko sprawdzonego SQL z wydania aplikacji. Każdy wpis ma zawierać jedno polecenie dotyczące głównej bazy. Sterowanie transakcją, podłączanie innych plików i wykonywanie kodu od użytkownika są poza zakresem. Biblioteka nie interpretuje migracji C# i nie generuje wpisów EF Core. Jeżeli wzorzec wymaga nowego wpisu historii, jego dodanie należy do kroku SQL.
- **Plan.** Schematy muszą tworzyć ciąg bez powtórzeń. Identyfikator aplikacji pozostaje stały, `user_version` nie może maleć, a lista migracji EF Core zachowuje dotychczasowe wpisy jako prefiks. Każda zmiana samych danych wymaga odróżnialnej wersji schematu. Biblioteka nadaje `user_version` z docelowego wzorca po wykonaniu poleceń kroku.
- **Wykonanie.** Biblioteka rozpoznaje etap po schemacie kopii SQLite i wykonuje pozostałe kroki w jednej transakcji z włączonymi kluczami obcymi. Po każdym kroku porównuje schemat ze wzorcem. Nieznany schemat lub błąd polecenia przerywa migrację. Dla ostatniej wersji powstaje sprawdzona kopia bez ponownego wykonania poleceń.
- **Odbiór.** Plik docelowy musi mieć nową nazwę. Po zatwierdzeniu transakcji moduł sprawdza integralność i klucze obce, publikuje plik i zwraca jego SHA-256. Wynik i plik roboczy są jawne. Użyj chronionego katalogu. Zatrzymaj zapisy przed ostatecznym przeniesieniem danych. Zmiany po pobraniu obrazu źródła nie przechodzą do kopii. Przed przełączeniem niezależnie porównaj dane, ponieważ zgodność schematu nie potwierdza poprawności ich przekształcenia.

[Testy](../../java/openbullet-database/src/test/java/org/openbullet/database/DatabaseMigrationTest.java) obejmują wznowienie od wersji pośredniej, ponowienie, nieznany schemat, brak wpisu EF Core i awarię drugiego kroku. W osobnej próbie z Pythonem i SQLite 3.53.1 porównano 10 000 wierszy z Unicode, NULL i BLOB. Podczas tworzenia kopii w WAL trwała niezatwierdzona transakcja usuwająca dane. Wynik odpowiadał ostatniemu zatwierdzonemu stanowi po zastosowaniu planowanej zmiany.

#### Szyfrowane kopie SQLite

Do nowych kopii używaj `saveEncrypted`. Samo rozszerzenie `.enc` nie włącza szyfrowania. W przykładzie `password` jest niepustą tablicą `char[]` z silnym hasłem pobranym z zaufanego źródła. Przechowuj hasło oddzielnie od kopii. Biblioteka nie zapisuje go i nie oferuje odzyskiwania hasła.

```java
Path database = Path.of("UserData", "OpenBullet.db");
Path archive = Path.of("backups", "before-migration.db.enc");
try {
    String digest = DatabaseBackup.saveEncrypted(database, archive, password);
    DatabaseBackup.verifyEncrypted(archive, password);
    // Zachowaj digest w zaufanym rejestrze razem z datą i nazwą bazy.
} finally {
    java.util.Arrays.fill(password, (char) 0);
}
```

- `saveEncrypted` pobiera spójny obraz SQLite razem z zatwierdzonymi stronami WAL, sprawdza jego strukturę i klucze obce, po czym szyfruje go i publikuje pod nową nazwą. Zwraca SHA-256 zaszyfrowanego pliku. Istniejące kopie pozostają bez zmian. Aby zaszyfrować wcześniejszą samodzielną kopię SQLite, użyj jej jako źródła i wskaż nowy plik docelowy.
- `verifyEncrypted` uwierzytelnia cały strumień bez zapisywania odszyfrowanych danych na dysku. Nie otwiera bazy. Przed przywróceniem porównaj SHA-256 z rejestrem, aby wykluczyć podstawienie innej poprawnej kopii chronionej tym samym hasłem.
- Po zatrzymaniu wszystkich połączeń z docelową bazą pobierz hasło ponownie i wywołaj `DatabaseBackup.restoreEncrypted(archive, password, database)`. Po użyciu wyczyść tablicę. Metoda uwierzytelnia dane, weryfikuje SQLite i dopiero wtedy podmienia plik. Jeśli baza już istniała, zwraca `Optional<Path>` ze ścieżką do `before-restore-*.db.enc` zaszyfrowanego tym samym hasłem. Sprawną poprzednią bazę można odtworzyć przez `restoreEncrypted`. Uszkodzony plik zachowany przed podmianą może nie przejść kontroli SQLite.

**Zakres ochrony.** Baza robocza pozostaje jawna. Tymczasowy obraz SQLite powstaje w katalogu źródła przy tworzeniu kopii i w katalogu docelowym przy odtwarzaniu. Oba katalogi wymagają prawa zapisu i ochrony przed innymi użytkownikami. Biblioteka usuwa pliki tymczasowe przy wyjściu z operacji, także po błędzie. Nagłe przerwanie procesu może pozostawić plik na dysku. Używaj chronionego, szyfrowanego nośnika. Kopii nie należy umieszczać w tym samym miejscu co jedyny egzemplarz bazy.

**Format wersji 1.** Nagłówek zawiera trzy bajty ASCII `OBD`, bajt wersji `01` i losową 16-bajtową sól. PBKDF2-HMAC-SHA256 z 600 000 iteracji wyprowadza 256-bitowy klucz wejściowy dla Google Tink Streaming AEAD (`AES256_GCM_HKDF_1MB`). Tink wiąże nagłówek ze strumieniem jako dane uwierzytelniane. Format jest odrębny od kopii JSON ustawień.

[Testy szyfrowania](../../java/openbullet-database/src/test/java/org/openbullet/database/EncryptedBackupTest.java) obejmują m.in. błędne hasło, ucięcie strumienia na granicy segmentu, zmianę ostatniego bajtu, cofnięcie odtworzenia i odrzucenie danych spoza SQLite. W osobnej próbie przy limicie sterty `-Xmx32m` zapisano, sprawdzono i odtworzono bazę o rozmiarze 67 207 168 bajtów. Python sprawdził integralność SQLite i zgodność sum SHA-256 dla 64 rekordów po 1 MiB.

#### Kopie jawne i wspólne wymagania odtwarzania

**Metoda `save` tworzy zwykły, niezaszyfrowany plik SQLite.** Przechowuj ją i pliki sprzed odtworzenia w prywatnym katalogu na chronionym nośniku. Katalogi muszą istnieć. Każda kopia wymaga nowej nazwy. Zwróconą sumę SHA-256 zachowaj oddzielnie w zaufanym miejscu wraz z identyfikatorem bazy, wersją aplikacji i datą. Sama suma nie potwierdza pochodzenia pliku, jeśli ktoś może zmienić również zapis sumy.

```java
Path database = Path.of("UserData", "OpenBullet.db");
Path snapshot = Path.of("backups", "before-migration.db");
String digest = DatabaseBackup.save(database, snapshot);
DatabaseBackup.verify(snapshot, digest);
```

`save` korzysta z mechanizmu SQLite Online Backup. Obejmuje zatwierdzone strony z WAL. Pozwala na otwarte połączenia ze źródłem. Długotrwałe blokady mogą przerwać kopiowanie. Po sprawdzeniu kopii moduł publikuje ją pod nową nazwą za pomocą dowiązania twardego i usuwa nazwę tymczasową. System plików musi obsługiwać dowiązania twarde. Gdy docelowa nazwa jest już zajęta, operacja kończy się błędem.

**Przywracanie wykonuj po zatrzymaniu wszystkich użytkowników docelowej bazy.** Brak plików dziennika nie dowodzi zamknięcia połączeń. Moduł odmawia podmiany przy obecności `-wal`, `-shm` lub `-journal`. Jeśli pozostały po awarii, zachowaj cały zestaw i wykonaj odzyskiwanie SQLite przed ponowną próbą. Ręczne usunięcie dziennika może zniszczyć zatwierdzone zmiany.

```java
// snapshot i digest pochodzą z wybranej, zaufanej kopii.
Optional<Path> previous = DatabaseBackup.restore(snapshot, digest, database);
```

1. Wykonaj próbę, wskazując nową ścieżkę docelową. Moduł weryfikuje sumę skopiowanych bajtów, `PRAGMA integrity_check`, `PRAGMA foreign_key_check` i obecność tabeli użytkownika. Osobno potwierdź zgodność schematu z wersją aplikacji i oczekiwane dane.
2. Przy właściwym odtworzeniu istniejący plik trafia do osobnego `before-restore-*.db` w katalogu docelowym. Metoda zwraca jego ścieżkę. Zachowuje również plik uszkodzony lub pusty, który może nie nadawać się do ponownego użycia. Podmiana wymaga przeniesienia atomowego. Gdy wcześniej pliku nie było, wynikiem jest `Optional.empty()`.
3. Przed wznowieniem zapisów sprawdź odtworzoną bazę. Aby umożliwić powrót, przed operacją wykonaj oddzielną, zweryfikowaną kopię bieżącej sprawnej bazy i zachowaj jej sumę. W razie potrzeby przywróć ją tą samą metodą.

Metody zgłaszają `IOException` lub `SQLException`. Korzystają z plików tymczasowych obok celu. Zapewnij miejsce na kopię odtwarzaną i dotychczasową bazę. Dla sterownika na classpath uruchamiaj JVM z `--enable-native-access=ALL-UNNAMED`. Maven dodaje tę opcję do testów modułu.

[Testy SQLite](../../java/openbullet-database/src/test/java/org/openbullet/database/DatabaseBackupTest.java) korzystają z baz tymczasowych. Obejmują WAL, otwartą transakcję, indeksy, `rowid`, wersję schematu, Unicode, wartości NULL, BLOB, uszkodzenia oraz powrót do poprzedniego pliku. W osobnej próbie SQLite 3.53.1 w Pythonie utworzył 10 000 wierszy z datami i danymi binarnymi. Po wykonaniu kopii i przywróceniu przez Javę wszystkie wiersze zgadzały się z ostatnim zatwierdzonym stanem.

## 2. Kolejność migracji pozostałych części

Poniższa tabela opisuje długoterminowy zakres prac. [Bieżące priorytety](POSTEP.md#kolejność-kolejnych-prac) obejmują testy ekranowe Desktop oraz podłączenie modułu HTTP do hosta. [Wspólny model](CORE.md#ustawienia-web-i-desktop-bez-sqlite) działa już bez SQLite. Diagnostyka i [podpisana kopia](MODELE.md#podpisana-sesja-kopii) mogą już używać wspólnej konfiguracji hosta. Odczyt preferencji w CLI jest już dostępny w ramach diagnostyki. Przeniesienie całej konsoli C# pozostaje odrębnym zadaniem.

| Etap | Zakres i zależności | Co sprawdzić przed przejściem dalej |
|---|---|---|
| 1. Biblioteka | Sklasyfikować pozostałe publiczne typy `RuriLib.*` i ich testy jako przenoszone, zastępowane przez JDK lub wycofywane. Rozszerzać [mapę metod i testów](API.md) o kolejne typy. | Każdy zachowany typ ma konsumenta i test. Dla świadomych odstępstw wskazać powód oraz konsekwencje dla użytkownika. |
| 2. Dane i konsola | [Core](../../OpenBullet2.Core/OpenBullet2.Core.csproj) używa EF Core i SQLite. Oddzielić model od dostępu do danych. Kopie SQLite korzystają już z JDBC. Można wymagać zgodności schematu przy odtworzeniu. Można wykonać plan migracji na osobnej kopii. Dla rewizji `6b244ac7` dostępny jest [plan przeniesienia zgodnej bazy](MODELE.md). Zmiany między wersjami wymagają osobnych planów. [Console](../../OpenBullet2.Console/OpenBullet2.Console.csproj) zależy bezpośrednio od RuriLib, więc lokalne operacje, np. prezentacja rozmiarów, można przetestować przed ukończeniem bazy. | Na syntetycznej kopii SQLite porównać klucze, liczby rekordów, wartości puste, Unicode i daty. Sprawdzić ponowny import i odtworzenie kopii. Dla konsoli porównać tekst, strumień błędów i kody wyjścia. |
| 3. Serwer | [Web](../../OpenBullet2.Web/OpenBullet2.Web.csproj) zależy od Core. Zdefiniować kontrakty OpenAPI dla zachowanych funkcji, np. ustawień użytkownika. Osobno zinwentaryzować zdarzenia SignalR. Zwykły WebSocket nie gwarantuje zgodności z klientem SignalR. | Testy kontraktowe obejmują statusy HTTP, nazwy pól JSON, brak uprawnień, niezależność danych użytkowników i zgodność komunikatów z klientem. |
| 4. Przeglądarka | [Angular 17](../../openbullet2-web-client/package.json) zachować w pierwszym wydaniu. Jeśli cały interfejs ma powstawać w Javie, po ustabilizowaniu API zastąpić widoki stronami renderowanymi na serwerze, zaczynając od ustawień. | Porównać te same scenariusze użytkownika w obu wersjach. Sprawdzić dostępność z klawiatury, lokalizację i różnicę między milisekundami klienta a czasem serwera. |
| 5. Pulpit | [Native](../../OpenBullet2.Native/OpenBullet2.Native.csproj) to WPF na Windows. [Ekrany ustawień JavaFX](DESKTOP.md) współdzielą model z Web. | Na Windows sprawdzić zapis i odczyt ustawień, skalowanie, nawigację klawiaturą i uruchomienie pakietu na czystym systemie. |
| 6. Wydania | `OpenBullet2.Updater.Core`, `OpenBullet2.Web.Updater` i `OpenBullet2.Native.Updater` tworzą niezależną rodzinę. Analizę testów można zacząć po etapie 1. Ostateczny format paczek zależy od serwera i klienta desktopowego. Uwzględnić CI, kontenery, skrypty i licencję MIT. Wycofać zbędne narzędzia natywne z nowej dystrybucji. | Sprawdzić podpisy i sumy kontrolne, instalację, aktualizację, przerwanie operacji i powrót do poprzedniej wersji bez utraty ustawień. Pakiet docelowy działa bez .NET. |

## 3. Przełączenie i powrót do poprzedniej wersji

1. Dla każdej części prowadzić rejestr obejmujący źródło C#, decyzję, moduł docelowy, odpowiadające testy, odpowiedzialną osobę i zaakceptowane odstępstwa. Po pilotażu oszacować kolejne partie na podstawie liczby kontraktów i rzeczywistych rozbieżności. Sama liczba plików nie pozwala określić terminu.
2. Przed przełączeniem wykonać próbę na kopii danych. Na czas właściwego przejścia wstrzymać zapisy, zachować sprawdzoną kopię bazy i ustawień, a import wykonać do oddzielnego pliku. Tylko jedna wersja może przyjmować zapisy.
3. Jeśli kontrola integralności, uprawnień lub zgodności się nie powiedzie, wrócić do poprzedniej wersji i jej bazy przed otwarciem zapisów. Po wznowieniu zapisów wymagane jest uzgodnienie nowych danych. Przywrócenie samej starej kopii utraciłoby zmiany.
4. Wycofać stare artefakty dopiero po próbie odtworzenia, akceptacji różnic funkcjonalnych i udanym wydaniu na czystym środowisku. W raporcie rozdzielić testy przeniesione, zastąpione, pominięte i niewykonane.
