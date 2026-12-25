# Pulpit JavaFX

[openbullet-desktop-settings](../../java/openbullet-desktop-settings) łączy ustawienia, historię preferencji i lokalną diagnostykę w jednym oknie. Korzysta ze [wspólnego modelu Web i Desktop](CORE.md#ustawienia-web-i-desktop-bez-sqlite). Poniższy zrzut przedstawia polski interfejs z motywem Ocean.

![Podgląd motywu Ocean, palety i ustawień edytora](podglad-javafx.png)

## Aktualizacje

Zainstalowany pulpit sprawdza wydania GitHub raz przy uruchomieniu, w tle. W **Ogólnych** ustaw kanał i zapisz formularz. Zmiana obowiązuje od następnego uruchomienia. Kanał stabilny jest domyślny. Testowy uwzględnia też wersje przedpremierowe. Kanał wyłączony i nieznany numer pomijają połączenie. Wersja JAR i test pakietu nie sprawdzają wydań.

Od wersji 0.1.3 kliknięcie powiadomienia na pasku bocznym pobiera pakiety bieżącej i nowej wersji. Pasek pokazuje postęp, a przycisk anulowania pozwala przerwać pobieranie. Po weryfikacji podpisów pulpit prosi o zgodę na zamknięcie i instalację. Zapisz zmiany przed potwierdzeniem. [Aktualizacja i odzyskiwanie](WYDANIA.md#aktualizacja-i-odzyskiwanie) działają bez Pythona i osobnego JDK. Od wersji 0.1.4 pulpit weryfikuje podpisy OpenPGP w Javie. Wymaga zaufanego klucza wydawcy i podpisanych wydań obu wersji. Na Linuksie instalację autoryzuje się przez `pkexec`.

## Instalacja bez JDK

Z [GitHub Actions](https://github.com/chirty93-cloud/OpenBullet2/actions/workflows/java-values.yml?query=branch%3Amigration%2Fjava-27) pobierz archiwum odpowiednie dla systemu x64. Rozpakuj ZIP przed instalacją. Paczka zawiera instalator i jego sumę SHA-256. Instalator jest niepodpisany. Suma pomaga wykryć uszkodzenia pobranego pliku. Pobieraj obydwa pliki z zaufanego uruchomienia CI.

### Windows x64

Pobierz `desktop-installer-Windows-x64`. W katalogu rozpakowanego instalatora uruchom PowerShell.

```powershell
$msi = "OpenBulletDesktop-0.1.20-windows-x64.msi"
$expected = (Get-Content "$msi.sha256" -Raw).Split(" ")[0]
if ((Get-FileHash $msi -Algorithm SHA256).Hash -ne $expected) { throw "Niezgodna suma SHA-256" }
Start-Process -FilePath $msi -Wait
```

Instalacja dotyczy bieżącego użytkownika. Uruchom **OpenBulletDesktop** z menu Start. Domyślne dane aplikacji znajdują się w `%LOCALAPPDATA%\OpenBulletDesktopData\UserData`.

**Aktualizacja z 0.1.0 na Windows.** Zamknij aplikację i skopiuj `%LOCALAPPDATA%\OpenBulletDesktop\UserData` poza katalog programu. Uruchom nowy MSI bez wcześniejszego odinstalowania starej wersji. Samodzielne usunięcie wersji 0.1.0 może skasować profil. Nowy instalator przenosi domyślny profil do katalogu `OpenBulletDesktopData` przed usunięciem starego programu. Jeśli istnieją oba profile, zachowaj ich kopie i rozwiąż konflikt przed ponowieniem aktualizacji. Jeśli instalacja przerwie się po przeniesieniu danych, pozostaną one w nowej lokalizacji.

### Linux x64

Pobierz `desktop-installer-Linux-x64`. W dystrybucji zgodnej z pakietami DEB i zależnościami GTK 3 wykonaj poniższe polecenia w katalogu rozpakowanego instalatora.

```sh
sha256sum -c OpenBulletDesktop-0.1.20-linux-x64.deb.sha256 &&
  sudo apt install ./OpenBulletDesktop-0.1.20-linux-x64.deb
```

W środowisku graficznym uruchom `/opt/openbullet-desktop/bin/OpenBulletDesktop`. Dane znajdują się w `$XDG_DATA_HOME/OpenBulletDesktop/UserData` lub domyślnie w `~/.local/share/OpenBulletDesktop/UserData`.

Na obu systemach można podać ścieżkę do własnego katalogu danych jako pierwszy argument programu. Katalogi wskazane ręcznie oraz profile z wersji JAR wymagają osobnego przeniesienia. Przed pierwszym uruchomieniem z istniejącymi danymi wykonaj kopię katalogu wraz z zaszyfrowaną historią i motywami.

## Budowanie instalatorów

[Skrypt](../../java/tools/package_desktop.py) wymaga Pythona 3.10+, JDK 27 ze zmienną `JAVA_HOME` i kompilacji na docelowym systemie x64. Windows wymaga WiX Toolset (w CI dostępne są narzędzia WiX 3), JDK z narzędziem jimage oraz narzędzi Visual Studio Build Tools z MSVC x64 i Windows SDK do zbudowania akcji migracji profilu. Linux wymaga `fakeroot` i `dpkg-dev`. W katalogu `java` uruchom `./mvnw -B -pl openbullet-desktop-settings -am clean verify` (Windows używa `mvnw.cmd`), a następnie `python tools/package_desktop.py`. Wyniki trafiają do `openbullet-desktop-settings/target/installers`.

CI korzysta z Azul Zulu JDK 27 na obu platformach. `jlink` tworzy środowisko uruchomieniowe z modułów JDK. `jpackage` dołącza JavaFX i biblioteki aplikacji oraz tworzy natywny program i instalator. [Test pakietu](../../java/openbullet-desktop-settings/src/main/java/org/openbullet/desktop/BundleCheck.java) uruchamia program bez systemowej Javy w PATH przed pakowaniem oraz po wyodrębnieniu instalatora. Sprawdza lokalizację JVM, renderowanie JavaFX w trybie Headless, SQLite w pamięci i zapis zaszyfrowanej historii w katalogu testowym. CI sprawdza również instalację w trybie cichym, aktualizację i usuwanie z zachowaniem profilu. Kreator i skróty wymagają osobnej kontroli ręcznej. Zobacz [testy i wydania](WYDANIA.md).

## Uruchomienie wersji JAR z JDK

Użyj JDK 27 i środowiska graficznego. W katalogu `java` uruchom `./mvnw -B -pl openbullet-desktop-settings -am clean verify` (Windows używa `mvnw.cmd`). Następnie przejdź do `openbullet-desktop-settings`. Możesz też rozpakować artefakt `desktop-settings-ubuntu-latest` lub `desktop-settings-windows-latest` z GitHub Actions i przejść do katalogu zawierającego `examples` i `target`. Biblioteki JavaFX są zależne od systemu i architektury.

```sh
java -Duser.language=pl --module-path target/lib --add-modules javafx.controls --enable-native-access=javafx.graphics -jar target/openbullet-desktop-settings-0.1.0-SNAPSHOT.jar examples
```

Dla wersji angielskiej użyj `-Duser.language=en`. Bez tej opcji obowiązuje język JVM. Ostatni argument to zaufany katalog danych z plikiem `OpenBulletSettings.json` i opcjonalnym podkatalogiem `Themes`. Domyślnie jest to `UserData` względem katalogu roboczego. Ekran nie przetwarza `appsettings.json`. Pracuj na kopii [przykładów](../../java/openbullet-desktop-settings/examples), jeśli zamierzasz zapisywać zmiany.

## Główne okno

[DesktopShell](../../java/openbullet-desktop-settings/src/main/java/org/openbullet/desktop/DesktopShell.java) zarządza jedną sceną i aktywnym widokiem. Panel boczny pozostaje widoczny podczas przewijania. Wybierz ekran myszą albo skrótem.

| Skrót | Widok | Działanie F5 |
|---|---|---|
| Alt+1 | Wygląd | Odrzuca zmiany wyglądu i odczytuje plik ponownie. |
| Alt+2 | Ogólne | Odrzuca zmiany preferencji ogólnych i ponownie odczytuje plik. |
| Alt+3 | Historia | Blokuje podgląd wersji. |
| Alt+4 | Diagnostyka | Powtarza sprawdzenie z wybranym wzorcem. |
| Alt+5 | Aktualizacje | Odświeża historię, rozmiary kopii, limity i zaufane klucze. |
| Alt+6 | O programie | Dane są częścią pakietu i pozostają stałe. |
| Alt+7 | Historia zmian | F5 ponownie wczytuje zasób i zachowuje filtr. |
| Alt+8 | Raporty | Ponownie sprawdza i odczytuje wybrane archiwum. |
| Alt+9 | Scenariusze | Sprawdza bieżący formularz i wyświetla wynik bez ponownego odczytu pliku. |

Ctrl+S działa w aktywnym formularzu. Zmiana widoku zachowuje wersje robocze obu formularzy, blokuje otwartą historię i anuluje oczekiwanie na wynik diagnostyki. [Wspólny pasek błędów](../../java/openbullet-desktop-settings/src/main/java/org/openbullet/desktop/DesktopErrors.java) wyświetla tłumaczone komunikaty bez ścieżek, zapytań SQL ani treści wyjątków. Błędy walidacji formularzy pozostają przy polach.

## O programie

[AboutView](../../java/openbullet-desktop-settings/src/main/java/org/openbullet/desktop/AboutView.java) przenosi informacje z [ekranu WPF](../../OpenBullet2.Native/Views/Pages/About.xaml) i [okna licencji](../../OpenBullet2.Native/Views/Dialogs/LicenseDialog.xaml). Pełny tekst MIT można zaznaczyć i skopiować. Pochodzi z aktualnego [LICENSE](../../LICENSE) w repozytorium. Lista współtwórców pochodzi z [CONTRIBUTORS.md](../../CONTRIBUTORS.md). Kliknięcie odsyłacza otwiera repozytorium migracji lub jego stronę zgłoszeń.

Pulpit wyświetla osobno wersję instalatora, kompilacji Maven oraz uruchomionej Javy. Przy uruchomieniu z JAR-a zamiast numeru instalatora pojawi się oznaczenie `JAR`. Wyświetlenie informacji nie wymaga pobierania danych z sieci.

## Historia zmian

Alt+7 otwiera pierwsze wydanie z [CHANGELOG.md](../../CHANGELOG.md) dołączonego podczas budowania aplikacji. Wybierz wersję z listy albo wpisz część numeru, daty lub opisu. Filtr pomija wielkość liter. Przycisk „Wyczyść” przywraca pełną listę. Tekst Markdown można kopiować. Odsyłacze pozostają zwykłym tekstem.

Zaznacz **Porównaj wydania** i ustaw obie wersje. Dla zakresu od 0.2.5 do 0.3.1 zobaczysz pełne wpisy 0.3.1 i 0.3.0. Wersja początkowa jest pomijana. O kolejności decyduje pozycja w pliku, także dla wydań z tego samego dnia. Filtr ogranicza wyniki do pasujących wpisów w tym zakresie. F5 zachowuje wybór. Odznaczenie pola przywraca podgląd pojedynczych wydań.

Kliknij **Eksportuj porównanie…**, wybierz Markdown, HTML lub PDF w oknie zapisu i podaj nową nazwę pliku. Aplikacja dopisuje rozszerzenie wybranego formatu. Eksport obejmuje pełne wpisy widoczne w momencie rozpoczęcia zapisu. Pustego porównania nie można zapisać. Istniejące pliki pozostają bez zmian.

Markdown zachowuje treść wpisów w UTF-8. HTML działa offline, a odsyłacze i znaczniki z historii wyświetla jako tekst. PDF ma format A4, numerację stron i osadzoną czcionkę [Liberation Sans](../../java/openbullet-reporting/src/main/fonts/LiberationSans-LICENSE.txt). Zapis odbywa się w tle.

Numery i daty dotyczą projektu źródłowego. Wersję instalatora sprawdzisz w zakładce „O programie”, a operacje na tym komputerze w historii aktualizacji.

## Historia aktualizacji

Na ekranie **Aktualizacje** wybierz wpis oznaczony jako **Kopia ratunkowa**. **Sprawdź pakiety** ponownie sprawdza podpisy i sumy obu instalatorów. **Przywróć wersję** jest dostępne w zainstalowanym pulpicie, jeśli wersja docelowa wpisu odpowiada bieżącej wersji. Przed potwierdzeniem zapisz zmiany i wykonaj kopię danych. Wycofanie zmienia program i JVM. Nie cofa zmian dokumentów ani schematu bazy.

**Usuń kopię** po potwierdzeniu usuwa oba instalatory oraz kopię aplikacji. Wpisy historii pozostają dostępne. W trakcie odzyskiwania zarządzanie kopiami jest zablokowane. [Procedura awaryjna](WYDANIA.md#przerwana-instalacja-javafx) opisuje start z katalogu ratunkowego.

### Miejsce i retencja

Na ekranie **Aktualizacje** (Alt+5) sprawdź rozmiar każdej kopii, łączną wielkość plików w katalogach sesji i wolne miejsce na ich dysku. Wartości w MiB oznaczają sumę długości plików. Fizyczna zajętość dysku może być inna. Przed pobraniem pliku i utworzeniem kopii aplikacji pulpit sprawdza dostępne miejsce z zapasem 32 MiB. Uwzględnij też miejsce potrzebne instalatorowi na dysku docelowym.

**Automatyczne usuwanie jest domyślnie wyłączone.** Aby je włączyć, zaznacz pole, ustaw liczbę kopii, liczbę dni i limit MiB, a następnie wybierz **Zapisz retencję**. Wstępne wartości to 3 kopie, 90 dni i 1024 MiB. Przed zatwierdzeniem zobaczysz liczbę usuwanych kopii i szacowany odzysk miejsca. Przy następnym uruchomieniu zainstalowanego pulpitu porządkowanie wykona się już bez pytania. Aby je zatrzymać, odznacz pole i zapisz.

Pulpit usuwa zakończone kopie od najstarszej, jeśli przekraczają choć jeden limit. Zachowuje najnowszą i ostatnią dla aktualnie zainstalowanej wersji. To może skutkować przekroczeniem limitu. Niezakończone sesje wliczają się do zajętości dysku, ale nie są automatycznie usuwane. Historia pozostaje dostępna. Jeśli zmieni się lista kopii do usunięcia, odśwież ekran i ponów zapis.

### Zaufane klucze wydawcy

1. Wybierz **Dodaj klucz** i wskaż plik z jednym publicznym kluczem głównym OpenPGP, opcjonalnie zawierającym podklucze. Akceptowane są postać binarna i ASCII Armor. Nie podawaj klucza prywatnego.
2. Wpisz pełny odcisk klucza głównego uzyskany niezależnym, zaufanym kanałem. Nie kopiuj odcisku wyłącznie z okna importu. Po zapisaniu sprawdź odcisk i ważność na liście.
3. Przy planowanej rotacji dodaj nowy klucz obok starego. Zostaw oba, dopóki bieżący instalator lub potrzebne kopie wymagają starego podpisu. Wybierz **Sprawdź pakiety** dla zachowywanych kopii.
4. Aby zakończyć rotację, zaznacz stary klucz i wybierz **Usuń zaufanie**. **Zastąp wybrany klucz** umożliwia natychmiastową wymianę w jednym zapisie. Gdy stary klucz został przejęty, wycofaj go od razu. Usunięcie ostatniego klucza blokuje instalację i odzyskiwanie wymagające podpisów.

Aplikacja nie pobiera kluczy ani informacji o ich unieważnieniu. W czasie oczekującego odzyskiwania zmiana zaufania i retencji jest zablokowana. W razie konfliktu po zmianach w innym oknie użyj F5.

## Scenariusze

![Edytor syntetycznej osi czasu z wynikiem pomiaru dostępności](scenariusze-javafx.png)

Alt+9 otwiera edytor syntetycznej dostępności zabezpieczeń. **Nowy przykład** przywraca dziesięciominutową oś czasu dziennika audytowego. **Otwórz JSON…** wczytuje [scenariusze v1 i v2](../../java/openbullet-scenarios/README.md). W razie błędu formularz zachowuje bieżącą zawartość.

Podaj czas trwania oraz limit pojedynczej przerwy w sekundach. Każdy wiersz zawiera przesunięcie i stan, np. `0 AVAILABLE`, `180 UNAVAILABLE` lub `300 UNKNOWN`. Używaj kropki dziesiętnej. **Sprawdź i pokaż wynik** (F5) ocenia wyłącznie wpisane stany. Nie wysyła żądań do usług. Wynik pokazuje czasy dostępności, niedostępności, braku danych i najdłuższej przerwy.

Kliknij odcinek wykresu lub wybierz go z listy. Zmień początek albo stan i kliknij **Zastosuj**. **Wstaw** dodaje odczyt o nowym czasie. **Usuń** usuwa wybrany odczyt. Szary fragment przed pierwszym odczytem oznacza brak danych. Można tam wstawić odczyt. Po ręcznej edycji tekstu naciśnij F5, aby sprawdzić dane i odtworzyć wykres.

W **Bibliotece scenariuszy** podaj nazwę i wybierz **Zapisz kopię**. Polecenie **Wczytaj** otwiera wybrany wpis. Każda kopia wymaga wolnej nazwy w katalogu `Scenarios` profilu. Zapis wymaga systemu plików obsługującego dowiązania twarde.

**Zapisz w raportach** tworzy oddzielny plik JSON w `SimulationReports` z czasem UTC w nazwie i otwiera panel **Symulacje dostępności** w Raportach (Alt+8). Wybierz przebieg, aby obejrzeć podsumowanie i listę przedziałów lub wyeksportować dokument Markdown, HTML albo PDF. Aplikacja przelicza wynik z zapisanych odczytów przy otwarciu. Edycja wersji roboczej nie zmienia kopii. Pliki symulacji są lokalne i nie podlegają kontroli sum ani retencji archiwum diagnostyki bazy.

**Zapisz JSON jako…** (Ctrl+S) zapisuje nowy plik v2. Zmiana widoku zachowuje wersję roboczą. Otwarcie innego scenariusza, przywrócenie przykładu i zamknięcie okna wymagają potwierdzenia odrzucenia niezapisanych zmian.

### Porównanie osi dostępności

![Dwie osie dostępności i wspólne statystyki](porownanie-osi.png)

W **Raportach** (Alt+8) rozwiń **Porównanie osi dostępności**. Wybierz od dwóch do czterech różnych wpisów z biblioteki lub zapisanych raportów. Umieść scenariusz odniesienia na pierwszej wybranej osi i kliknij **Porównaj**. Aby usunąć wybór, ustaw kreskę. Po zmianie zestawu powtórz porównanie.

Wszystkie paski obejmują ten sam okres od zera do końca najkrótszego scenariusza. Zieleń oznacza dostępność, czerwień przerwę, a szarość brak danych. Najedź na odcinek, żeby odczytać jego granice. Podsumowanie liczy każdą sekundę wspólnego okna raz, nawet przy nakładających się przerwach.

Udziały stanów dotyczą całego okna. [Różnica w punktach procentowych](../../java/openbullet-simulation/README.md#porównanie-równoległych-osi) dotyczy tylko wspólnie obserwowanego czasu danej pary. Kreska oznacza brak takiego czasu. **Eksportuj porównanie…** zapisuje zestawienie liczbowe w Markdown, HTML lub PDF.

### Kontrola biblioteki scenariuszy

![Wyniki kontroli czterech lokalnych scenariuszy](kontrola-biblioteki.png)

W **Raportach** (Alt+8) rozwiń **Kontrola biblioteki scenariuszy** i kliknij **Sprawdź bibliotekę**. Program pobiera listę wpisów z katalogu `Scenarios` profilu. Obejmuje ona zwykłe pliki z rozszerzeniem `.json` o poprawnych [nazwach bibliotecznych](../../java/openbullet-scenarios/README.md#edycja-i-biblioteka). Podkatalogi, dowiązania symboliczne, niezapisane zmiany i kopie z `SimulationReports` pozostają poza kontrolą.

Każdy poprawny scenariusz jest oceniany przez pełny czas własnej osi. Limit czterech osi dotyczy tylko widoku porównania. Przekroczony limit przerwy to wynik symulacji. Nieobsługiwana wersja i błąd odczytu pliku mają oddzielne oznaczenia. Podsumowanie zlicza wszystkie sprawdzone wpisy oraz odczyty z poprawnych dokumentów.

**Anuluj** przerywa sprawdzanie bez publikacji częściowych wyników. Po zakończeniu wybierz **Eksportuj wyniki kontroli…** i zapisz zestawienie w Markdown, HTML lub PDF. Raport zawiera nazwy wpisów, wyniki, wersje schematu i liczby odczytów. Źródłowe pliki pozostają bez zmian.

## Raporty

1. Otwórz **Raporty** (Alt+8), kliknij **Otwórz archiwum…** i wskaż katalog utworzony przez [polecenie CLI](README.md) `report … --history <katalog>`. Używaj osobnego katalogu dla każdej bazy i hosta. Ekran czyta archiwalne pomiary JSON, w tym błędne i pominięte kontrole. Luźne pliki PDF, HTML i Markdown nie zawierają pełnych danych pomiarowych i nie są importowane.
2. Wyszukaj numer raportu, datę UTC w formacie `RRRR-MM-DD` lub host. Filtr wyniku uwzględnia wszystkie etapy kontroli. Trend integralności na liście odnosi się do poprzedniego pomiaru z licznikami, także gdy jest ukryty przez filtr.
3. Zaznacz **Porównaj z wcześniejszym raportem**. Wybierz starszy pomiar z tego archiwum. Podgląd zawiera oba wyniki oraz różnice liczników (nowszy minus starszy). Wzrost choć jednego licznika oznacza regresję. Gdy brakuje pomiaru albo liczba tabel się różni, pojawia się „Brak porównania”.
4. Kliknij **Eksportuj raport…** i wybierz nowy plik Markdown, HTML lub PDF. Eksport obejmuje bieżący podgląd pojedynczego pomiaru lub porównania. Nazwy plików źródłowych, dodatkowe pola i dowolne komunikaty błędów z JSON pozostają poza podglądem.

Odczyt i weryfikacja działają w tle bez otwierania SQLite. Archiwum pozostaje bez zmian. F5 i powrót na ekran ponownie wczytują dane. Niezgodność sumy, brak manifestu w niepustej historii lub przerwana rotacja blokują podgląd i eksport. W razie przerwanej rotacji użyj `verify-history <katalog>` w CLI, a następnie odśwież ekran. Suma SHA-256 sprawdza spójność plików, nie potwierdza ich pochodzenia.

### Trendy i zestawienia

Na ekranie **Raporty** (Alt+8) ustaw początek lub koniec okresu w kalendarzach UTC. Obie daty wchodzą do zakresu. **Wszystkie daty** usuwa tylko ograniczenia czasu, a **Wyczyść** resetuje też wyszukiwanie i filtr wyniku. Pusty albo odwrócony zakres blokuje eksport zestawienia.

Wykresy pokazują błędne identyfikatory oraz naruszenia kluczy obcych. Oś pozioma to kolejne widoczne raporty w kolejności archiwum, od najstarszego, w równych odstępach. Każdy wykres ma własną skalę od zera do maksimum. Najedź na punkt, aby odczytać wartość i czas UTC, albo kliknij, aby zaznaczyć raport. Wybór na liście wyróżnia ten sam pomiar na obu wykresach.

Podsumowanie uwzględnia wyłącznie pasujące raporty. Liczba regresji korzysta z trendów obliczonych względem poprzednich pomiarów w całym archiwum. Średnie i maksima pomijają brakujące liczniki. Kreska oznacza brak pomiaru, a zero jest prawidłowym wynikiem.

**Eksportuj zestawienie z wykresami…** zapisuje statystyki, wartości i czas każdego widocznego pomiaru oraz oba wykresy. PDF i HTML zawierają grafikę wektorową, a Markdown wykresy tekstowe. Pliki nie wymagają połączenia z siecią.

### Jakość danych

![Kontrola przykładowego pliku z pomiarami](jakosc-danych.png)

W **Raportach** (Alt+8) rozwiń **Jakość danych**. Dla CSV wybierz separator i określ, czy pierwszy rekord jest nagłówkiem. Kliknij **Sprawdź plik…**. Kontrola działa lokalnie i pozostawia plik bez zmian. **Eksportuj raport jakości…** zapisuje podsumowanie i maksymalnie 100 przykładów w Markdown, HTML lub PDF. W raporcie nie ma ścieżki, nazwy pliku, nazw kolumn ani wartości pól.

| Format | Reguły kontroli |
|---|---|
| CSV | Przecinek, średnik lub tabulator. Cudzysłowy pozwalają umieścić separator i nową linię wewnątrz pola. Podwójny cudzysłów w cytowanym polu oznacza jeden znak. Pierwszy rekord ustala liczbę kolumn. Nagłówek jest sprawdzany oddzielnie i nie wchodzi do numeracji danych. |
| TXT | Każdy wiersz to rekord. Tabulatory oddzielają pola. Liczbę pól wyznacza pierwszy wiersz. |
| JSON | Jeden obiekt lub tablica rekordów. Klucze obiektów na poziomie rekordów są porównywane z pierwszym obiektem. Kontrola wykrywa też powtórzone i puste klucze. Błąd składni zatrzymuje analizę JSON i oznacza wynik jako potencjalnie niepełny. |

Numeracja zaczyna się od 1. Duplikat oznacza kolejne wystąpienie całego rekordu. Wielkość liter i spacje mają znaczenie. Kolejność kluczy obiektu JSON nie ma znaczenia, kolejność elementów tablicy i zapis liczb mają znaczenie. Wiersze o błędnej liczbie pól lub błędnym cytowaniu są pomijane przy porównywaniu duplikatów. Puste pola obejmują białe znaki, JSON null oraz puste obiekty i tablice. Każda kategoria jest zliczana oddzielnie, więc w jednym rekordzie może wystąpić kilka problemów.

Kontrola obejmuje strukturę danych i kodowanie UTF-8. Nie weryfikuje biznesowych reguł poszczególnych kolumn. Limity na plik wynoszą 8 MiB, 100 000 rekordów i 400 000 wartości (w tym kontenery JSON). Maksymalna głębokość zagnieżdżenia pod rekordem JSON wynosi 64. Po przekroczeniu limitu aplikacja nie publikuje raportu.

## Diagnostyka

Po zakończeniu kontroli kliknij **Eksportuj diagnostykę…**. Raport obejmuje stan ustawień lokalnych, wynik kontroli bazy i dostępne liczniki. **Eksportuj integralność bazy…** zapisuje wyłącznie wynik kontroli bazy. Przycisk pozostaje nieaktywny, dopóki kontrola nie zwróci liczników. Ponowienie kontroli unieważnia poprzedni wynik.

Wybierz nowy plik Markdown, HTML lub PDF. Eksport zapisuje wynik z chwili rozpoczęcia zapisu, bez ponownego otwierania bazy. Raport nie zawiera ścieżek, nazwy wzorca, treści wyjątków ani rekordów użytkowników.

![Wyniki kontroli siedmiu tabel na testowej bazie EF Core](diagnostyka-javafx.png)

[Diagnostyka](../../java/openbullet-desktop-settings/src/main/java/org/openbullet/desktop/DiagnosticsView.java) sprawdza zapisane ustawienia i kolory w tle, niezależnie od stanu bazy. Brak pliku ustawień oznacza użycie wartości domyślnych. Brak bazy nie powoduje utworzenia pliku SQLite.

1. Zamknij aplikacje zapisujące do obu baz. Umieść kopię sprawdzanej bazy pod nazwą `OpenBullet.db` w katalogu danych przekazanym przy starcie.
2. Otwórz **Diagnostykę** i kliknij **Wybierz wzorzec**. Wskaż osobną, zaufaną bazę SQLite o oczekiwanym schemacie i historii migracji. Użyj zamkniętego wzorca bez plików WAL, SHM ani dziennika transakcji. Program odrzuca ten sam plik i dowiązania symboliczne.
3. Po wyborze program otwiera pliki tylko do odczytu. [CoreIntegrityRepository](../../java/openbullet-database/src/main/java/org/openbullet/database/CoreIntegrityRepository.java) sprawdza spójność SQLite, zgodność schematu, identyfikatory i klucze obce. Wynik pokazuje liczbę sprawdzonych tabel oraz liczniki naruszeń. Kreska oznacza brak wyniku.
4. Kliknij **Wyczyść wybór**, aby odłączyć wzorzec. Wybór obowiązuje do zamknięcia okna. Sprawdzenie nie modyfikuje formularzy ani historii preferencji.

### Monitor testów E2E Core

![Monitoring testów Core w JavaFX](monitor-e2e.png)

#### Uruchamianie w JavaFX

Na Linuksie przygotuj [zestaw CoreE2E](../../java/tools/CoreE2E/README.md) w zaufanej kopii repozytorium. Z głównego katalogu uruchom raz `java/tools/CoreE2E/test.sh`, aby zbudować wymagane pliki i sprawdzić izolację. Powtórz po zmianie źródeł. Przed uruchomieniem pulpitu ustaw zmienną w tej samej powłoce.

```bash
export OPENBULLET_CORE_E2E="$PWD/java/tools/CoreE2E"
```

Użyj zaufanego katalogu. Skrypt `run.py` uruchamia się na hoście i tworzy sandbox dla procesów testowych. JDK 27 i .NET muszą być dostępne w PATH. Sam instalator pulpitu nie zawiera zestawu deweloperskiego. Windows obsługuje podgląd dzienników i historii.

1. W **Diagnostyce** rozwiń **Monitor testów E2E Core** i wybierz **Uruchom Core E2E**. W oknie może działać jeden własny przebieg. Zmiana widoku nie zatrzymuje testów.
2. **Przerwij testy** zatrzymuje uruchomiony sandbox i zachowuje dotychczasowe pomiary. Zamknięcie okna w czasie testów zleca przerwanie i czeka na zapis raportów.
3. Po zakończeniu wybierz przebieg z listy **Historia przebiegów (UTC)**. Podkatalogi `E2ERuns` w profilu zawierają `events.jsonl`, `report.md`, `report.html` i `report.pdf`. Raport powstaje również po błędzie lub anulowaniu. Przy braku zakończonych procesów nie zawiera wykresów.
4. Pierwszy wykres pokazuje czas każdego zakończonego procesu w milisekundach, drugi sumę narastającą. Oś pozioma to kolejność zakończenia. Najedź na punkt, aby odczytać etap i czas. Suma pomija przerwy między procesami. Kod 1 bywa oczekiwany w testach błędnych danych.

#### Porównania i harmonogram E2E

Po udanym zakończeniu monitor wybiera najnowszy wcześniejszy udany przebieg z taką samą liczbą, kolejnością i nazwami etapów oraz kodami zakończenia zgodnymi z oczekiwaniami. Powtarzające się etapy są parowane według pozycji. Pierwszy taki przebieg stanowi punkt odniesienia. Błędne, niepełne i anulowane dzienniki są pomijane. Panel przelicza porównanie przy otwarciu historii. Zapisane raporty zachowują wynik z dnia wykonania testów.

Ostrzeżenie o możliwej regresji wymaga wzrostu o co najmniej 20% oraz spełnienia odpowiedniego progu. Dla czasu pojedynczego etapu próg wynosi 100 ms, dla sumy czasów procesów i sumy czasu CPU po 500 ms, a dla najwyższej próbki RSS 16 MiB. Ostrzeżenie nie zmienia wyniku testów funkcjonalnych. Zmiana sprzętu lub obciążenia może wpłynąć na pomiary.

Czas CPU oznacza sumę czasu procesora w trybie użytkownika i jądra. Bieżące procenty dotyczą ostatniego przedziału pomiarowego. Jeden w pełni zajęty rdzeń to 100%. RSS to pamięć rezydentna aktualnego procesu. Pokazywane maksimum pochodzi z próbek i może pominąć krótki skok. Kreska oznacza brak pomiaru, również w starszych dziennikach.

W **Diagnostyce** wybierz odstęp 5, 15, 30, 60, 120 lub 240 minut i zaznacz **Uruchamiaj w tej sesji co**. Pierwszy start nastąpi po wybranym odstępie. Panel pokazuje następny termin w czasie lokalnym. Terminy podczas aktywnego przebiegu lub obserwacji dziennika są pomijane. Wyłączenie harmonogramu zatrzymuje przyszłe uruchomienia. **Przerwij testy** dotyczy bieżącego przebiegu. Harmonogram działa podczas pracy pulpitu, również po przejściu do innej zakładki. Po ponownym uruchomieniu jest wyłączony. Każdy przebieg zajmuje miejsce w katalogu historii do czasu ręcznego usunięcia.

#### Zewnętrzny dziennik

Przycisk **Obserwuj JSONL…** otwiera plik trwającego lub zakończonego przebiegu. **Zatrzymaj podgląd** lub wyjście z diagnostyki zamyka obserwację zewnętrznego pliku. Zewnętrzny dziennik nie uruchamia poleceń ani nie generuje automatycznych raportów.

Panel odczytuje lokalny plik co 200 ms i czeka na zakończenie wiersza. Obsługuje maksymalnie 1 MiB, 1000 wpisów i 2048 bajtów na wiersz. Zatrzymuje się po dwóch minutach bez danych lub po błędzie odczytu. Komunikat o zakończeniu opiera się na wpisach dziennika. Używaj zaufanego pliku z własnego przebiegu.

## Ustawienia ogólne i nawigacja

Zakładki **Wygląd** i **Ogólne** zachowują osobne wersje robocze do zamknięcia okna. Ctrl+S zapisuje tylko aktywny formularz. F5 odrzuca jego zmiany i wczytuje dane z dysku. Przed zamknięciem okna zapisz każdą zmienioną zakładkę.

![Ogólne z wartościami domyślnymi](ogolne-javafx.png)

[Formularz](../../java/openbullet-desktop-settings/src/main/java/org/openbullet/desktop/GeneralEditor.java) obsługuje cztery lokalne pola sekcji `GeneralSettings`.

| Pole | Domyślnie | Zasady |
|---|---|---|
| `Culture` | `en` | Znacznik BCP 47 z językiem, np. `pl-PL`. Sprawdzana jest składnia. Język okna pozostaje zgodny z JVM. |
| `UpdateChannel` | 0 | Stabilny (0), testowy (1) lub wyłączony (2). Nieznany numer zostaje w pliku do chwili zmiany kanału. |
| `WarnConfigNotSaved` | włączone | Ostrzeżenie o niezapisanej konfiguracji. |
| `WarnDangerousConfig` | włączone | Ostrzeżenie przed niebezpieczną konfiguracją. |

**Przywróć domyślne** wypełnia formularz wartościami z modelu Core. Dopiero zapis zmienia plik. Przycisk zapisu jest niedostępny przy błędnych lub niezmienionych danych. Gdy preferencje na dysku różnią się od wczytanych, formularz blokuje nadpisanie i proponuje F5. Unikaj równoczesnej edycji z innych procesów.

[LocalPreferencesStore](../../java/openbullet-settings/src/main/java/org/openbullet/settings/LocalPreferencesStore.java) zapisuje tylko zmienione pola. Przed włączeniem historii tworzy lokalną, nieszyfrowaną kopię czterech poprzednich wartości w `LocalPreferences.bak.json`. Pozostałe pola JSON pozostają bez zmian.

## Podgląd i zapis

1. Wybierz Ocean lub Sand. Przełącznik podglądu CSS porównuje kolory wybranego motywu z lokalną paletą Desktop. Zatrzymaj wskaźnik na próbce, aby poznać nazwę pola. Przyciski wewnątrz przykładowego okna ilustrują kolory.
2. Kliknij **Zastosuj paletę do edycji**, aby skopiować widoczne kolory do formularza. Możesz też zmienić pojedynczą próbkę. Edycja wyłącza nakładkę CSS, pokazuje lokalne kolory i od razu aktualizuje podgląd. Po ponownym włączeniu nakładki ręczne zmiany mają pierwszeństwo.
3. Kliknij **Zapisz ustawienia** lub użyj Ctrl+S. Zapis obejmuje wybór motywu, zawijanie i zmienione kolory. Plik CSS pozostaje bez zmian. F5 przywraca podgląd z pliku i włącza nakładkę CSS, którą można wyłączyć, aby obejrzeć lokalne kolory.

## Import i eksport motywów

**Import CSS** instaluje w katalogu `Themes` paletę pod nazwą pliku. Wybierz zwykły plik UTF-8 z rozszerzeniem `.css` do 256 KiB. Import zachowuje wyłącznie rozpoznane deklaracje kolorów. Pustą paletę i kolizję nazw także przy różnicy wielkości liter aplikacja odrzuci. F5 anuluje wybór, sam plik pozostaje w katalogu.

**Eksport CSS** tworzy nowy plik ze wszystkimi 18 kolorami podglądu, w tym z niezapisanymi zmianami i przezroczystością. Wybierz nieużywaną nazwę. Eksport i import nie zastępują istniejących plików.

## Szyfrowana historia preferencji

![Porównanie kopii z ustawieniami na dysku i wybór dwóch pól](historia-javafx.png)

1. Otwórz **Historię**, wpisz dwukrotnie hasło i kliknij **Utwórz kopię i zastosuj limit**. Zachowaj hasło w bezpiecznym miejscu. Aplikacja nie przechowuje hasła do ponownego użycia i nie oferuje odzyskiwania hasła.
2. Pierwsza kopia obejmuje wartości zapisane na dysku z obu formularzy. Od tej chwili zapis w JavaFX wymaga hasła. Aplikacja dołącza do historii poprzedni stan przed zastąpieniem dokumentu. Jeśli wartości są identyczne z najnowszą wersją, pomija duplikat.
3. Kliknij **Odblokuj**, wybierz wersję źródłową i porównaj ją z inną wersją lub z zapisanymi ustawieniami. Po lewej stronie strzałki widnieje wartość porównywana, po prawej wartość ze źródła. Lista pokazuje tylko różnice.
4. Wybierz **Zapisane ustawienia** jako punkt odniesienia, zaznacz pola i kliknij **Wczytaj wybrane pola do formularzy**. Pozostałe zmiany robocze pozostaną w formularzach. Sprawdź każdy zmieniony formularz i zapisz go oddzielnie. F5 w formularzu odrzuca jego zmiany. F5 w Historii lub opuszczenie tej zakładki ukrywa porównanie i blokuje dostęp do wersji.
5. Domyślny limit to 10 wersji. Po odblokowaniu ustaw liczbę od 2 do 50, wpisz ponownie hasło i utwórz kopię, aby utrwalić limit. Najstarsze wersje są usuwane automatycznie. Zmniejszenie limitu poniżej liczby przechowywanych wersji wymaga potwierdzenia.

[Archiwum](../../java/openbullet-settings/src/main/java/org/openbullet/settings/PreferenceHistory.java) zawiera wyłącznie 24 edytowalne pola, numery i znaczniki czasu wersji oraz limit. Plik `PreferenceHistory.enc` ma limit 8 MiB. Zastosowano [SettingsCipher](../../java/openbullet-settings/src/main/java/org/openbullet/settings/SettingsCipher.java) z nagłówkiem OBH v1, AES-256-GCM i PBKDF2-HMAC-SHA256 z 600 000 iteracji. Uszkodzenie archiwum lub błędne hasło blokuje zapis. Archiwum i dokument są zastępowane atomowo każdy z osobna. Używaj jednego procesu i zaufanego katalogu danych.

**Zakres szyfrowania** obejmuje historię. Bieżące ustawienia w `OpenBulletSettings.json`, wcześniejsze jawne kopie i pliki CSS pozostają w dotychczasowym formacie. Zachowaj archiwum w katalogu danych. Przy uruchomieniu jego obecność włącza ochronę. Brak pliku w trakcie chronionej sesji blokuje zapis. Po ponownym uruchomieniu bez archiwum program użyje zwykłych kopii lokalnych.

## Przenoszenie i odzyskiwanie historii

W zakładce **Historia** przed każdą operacją wpisz aktualne hasło lokalne. Po użyciu aplikacja czyści pole. Jeśli na tym urządzeniu nie ma jeszcze historii, zacznij od importu lub utworzenia pierwszej kopii.

| Operacja | Co zrobić | Wynik |
|---|---|---|
| Zmień hasło | Wpisz dwukrotnie inne, nowe hasło w oknie dialogowym. | Wszystkie wersje i limit pozostają bez zmian. Wcześniejsze eksporty nadal wymagają starego hasła. |
| Eksportuj archiwum | Wskaż nowy plik z rozszerzeniem `.enc`. | Otrzymasz odrębną zaszyfrowaną kopię historii z hasłem obowiązującym w chwili eksportu. Istniejące pliki pozostaną bez zmian. |
| Importuj bez lokalnej historii | W pierwszym polu podaj hasło archiwum i wybierz plik. | Aplikacja przyjmie wersje, limit i hasło źródła. |
| Importuj do lokalnej historii | Podaj hasło lokalne, wybierz plik i potwierdź scalenie, wpisując hasło źródła. | Zostaną zachowane lokalne hasło i limit. Importowane wersje trafiają na początek listy. |

**Przed scaleniem wyeksportuj historię**, jeśli chcesz zachować także najstarsze wersje. Scalenie uwzględnia najwyżej tyle najnowszych wpisów źródła, ile wynosi lokalny limit. Kopie z tą samą datą i identycznymi polami są traktowane jako jeden wpis. Nowa partia otrzymuje lokalne numery wersji. Wpisy poza limitem są usuwane. Import pozostawia bieżący dokument ustawień i pliki CSS bez zmian.

[Obsługa plików](../../java/openbullet-settings/src/main/java/org/openbullet/settings/HistoryArchive.java) sprawdza uwierzytelnienie i strukturę historii przy odczycie. Przed publikacją zapisanego pliku program odczytuje go ponownie, odszyfrowuje i porównuje z oczekiwaną historią. Wymagany jest system plików obsługujący twarde dowiązania i atomowe przenoszenie plików. Używaj jednego procesu w katalogu danych.

Po przerwaniu zapisu otwórz **Historię** i odblokuj ją. Odzyskiwanie przebiega automatycznie po podaniu hasła.

- Jeśli istnieje `PreferenceHistory.enc`, program sprawdza zatwierdzone archiwum i dopiero po powodzeniu usuwa niezatwierdzony plik `PreferenceHistory.enc.pending`. Po przerwanej zmianie hasła przed zatwierdzeniem nadal obowiązuje dotychczasowe hasło.
- Jeśli pozostał tylko kompletny plik `.pending` z pierwszego zapisu, program sprawdza go przed przywróceniem docelowej nazwy. Nieudana weryfikacja pozostawia pliki na dysku. Uszkodzone archiwum główne wymaga osobnej sprawnej kopii.
- [Testy procesu](../../java/openbullet-settings/src/test/java/org/openbullet/settings/HistoryArchiveTest.java) zatrzymują potomną JVM po przygotowaniu i sprawdzeniu pliku. Odzyskiwanie dotyczy historii. Nie odtwarza niezapisanych zmian w formularzach.

## Kopie preferencji

Przed włączeniem historii każdy formularz ma jedną lokalną, nieszyfrowaną kopię poprzednich wartości. Każdy zapis zmian w danej zakładce zastępuje jej kopię. **Wczytaj kopię** zastępuje bieżącą wersję roboczą. Sprawdź podgląd, następnie zapisz lub anuluj przez F5.

- W **Ogólnych** przycisk **Utwórz kopię** po potwierdzeniu zapisuje cztery wartości z dysku do `LocalPreferences.bak.json`. Przywrócenie nieznanego numeru kanału po zmianie na inny wymaga obsługi poza formularzem.
- W **Wyglądzie** [CustomizationStore](../../java/openbullet-settings/src/main/java/org/openbullet/settings/CustomizationStore.java) zapisuje automatycznie motyw, zawijanie i 18 kolorów w `CustomizationSettings.desktop.bak.json`. Poprzedni plik `CustomizationSettings.web.bak.json` pozostaje przeznaczony dla czterech pól Web. Kopia nie zawiera arkusza CSS. Przed przywróceniem brakującego motywu zainstaluj go ponownie.

Brak dokumentu daje domyślne wartości w pamięci. Uszkodzony JSON blokuje zapis do czasu poprawienia pliku i odświeżenia. Przy braku motywu pozostaje paleta lokalna. Błędny kolor jest zastępowany wartością domyślną z komunikatem o nazwie pola.

## Zakres zgodności

[Podgląd](../../java/openbullet-desktop-settings/src/main/java/org/openbullet/desktop/Appearance.java) pokazuje 18 kolorów lokalnych, nazwę motywu edytora i wartość krycia. Obsługuje zapis WPF z kanałem alfa na początku. Dla CSS rozpoznaje deklaracje kolorów `#RGB`, `#RRGGBB` i `#RRGGBBAA` z nazwą pola, np. `--background-main`, oraz aliasy `--primary-color`, `--primary-color-text`, `--surface-ground`, `--surface-card`, `--surface-border` i `--text-color`. Ostatnia rozpoznana deklaracja danego koloru wygrywa bez uwzględniania selektorów. Moduł nie wykonuje dyrektyw `@import`, nie pobiera obrazów i nie odtwarza całej kaskady CSS przeglądarki.

[Testy JavaFX](../../java/openbullet-desktop-settings/src/test/java/org/openbullet/desktop/DesktopSettingsTest.java) uruchamiają scenę w trybie Headless z renderowaniem programowym. Sprawdzają obie lokalizacje, zmianę motywu, zapis, F5, Tab i powiększony tekst. [Testy modelu](../../java/openbullet-desktop-settings/src/test/java/org/openbullet/desktop/AppearanceTest.java) obejmują paletę, brak bazy, zachowanie danych i błędy zapisu.
