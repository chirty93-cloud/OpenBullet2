# Plan migracji do Javy 27

**Pierwszy rezultat do odbioru** to samodzielny moduł `rurilib-values` z konwersją rozmiarów i czasu. Ma przejść 16 przypadków z [kontrakty.json](kontrakty.json) na JDK 27 bez uruchamiania aplikacji, bazy ani usług sieciowych. Pozwoli to zmierzyć koszt zachowania zgodności przed podjęciem prac nad interfejsami.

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

W sprawdzonym środowisku dostępny był runtime OpenJDK 21 bez `javac`. Instalacja pełnego [JDK 27](https://jdk.java.net/27/) oraz sprawdzenie zgodności wtyczek kompilatora, testów i pomiaru pokrycia należą do zmiany 1. Nie wykonano jeszcze kompilacji JVM. Podane nazwy modułów i polecenia dotyczą planowanej struktury.

### Jak czytać dane referencyjne

- **S01–S04** pochodzą z [SizeConverterTests](../../RuriLib.Tests/Functions/Conversion/SizeConverterTests.cs). S05–S08 dodają zero, granice 1000 i 1024 oraz wartość ujemną. Pole `bytes` zawsze oznacza bajty. `bits` wpływa na wynik, a `binary` wybiera podstawę 1024. Zachować kropkę, zera końcowe i kolejność zaokrąglania. Przykładowo 1000 bajtów daje `1.00 KB`, a zero w trybie bitowym daje `0 bit`.
- **T01–T06** odpowiadają [TimeConverterTests](../../RuriLib.Tests/Functions/Time/TimeConverterTests.cs). W `parseUtc` porównywać chwilę i strefę, w `formatUtc` dokładny tekst z trzema cyframi milisekund i końcowym `Z`. T07 i T08 dotyczą czasu przed 1970 r. Dla `1969-12-31T23:59:59.500Z` konwersja C# do całych sekund obcina do zera. Java zwraca z `getEpochSecond()` wartość `-1`. Pierwsza wersja powinna zachować wynik C# równy `0`.
- **Weryfikacja źródła** objęła 10 oryginalnych testów xUnit i jeden dodatkowy test porównujący wszystkie 16 przypadków z implementacją C#. Uruchomiono je na .NET 10 w osobnym projekcie tymczasowym zawierającym te dwie klasy i ich testy. Oba przebiegi, UTC i Europe/Warsaw, zakończyły się wynikiem 11/11. Dziesięć przypadków w JSON powtarza oryginalne testy. To 16 różnych przypadków.
- **Przed stabilizacją API** określić zachowanie dla `long.MinValue`, błędnej precyzji, dat bez strefy i przekroczenia zakresu czasu. Dodać pary danych wejściowych i oczekiwanych kategorii błędów. Każda zmiana zachowania wymaga opisanej decyzji i nowego przypadku. Nie zmieniać oczekiwań wyłącznie po to, aby test przeszedł.

## 2. Kolejność migracji pozostałych części

| Etap | Zakres i zależności | Co sprawdzić przed przejściem dalej |
|---|---|---|
| 1. Biblioteka | Po pilotażu sklasyfikować pozostałe publiczne typy `RuriLib.*` i ich testy jako przenoszone, zastępowane przez JDK lub wycofywane. Kolejne małe partie to konwersje tekstu, bajtów i kompresja. | Każdy zachowany typ ma konsumenta i test. Dla GZip porównać odczyt danych w obu kierunkach zamiast identyczności skompresowanych bajtów. Uwzględnić uszkodzone dane i limit rozmiaru po rozpakowaniu. |
| 2. Dane i konsola | [Core](../../OpenBullet2.Core/OpenBullet2.Core.csproj) używa EF Core i SQLite. Oddzielić model od dostępu do danych. Zaproponować JDBC z wersjonowaniem schematu. [Console](../../OpenBullet2.Console/OpenBullet2.Console.csproj) zależy bezpośrednio od RuriLib, więc lokalne operacje, np. prezentacja rozmiarów, można przetestować przed ukończeniem bazy. | Na syntetycznej kopii SQLite porównać klucze, liczby rekordów, wartości puste, Unicode i daty. Sprawdzić ponowny import i odtworzenie kopii. Dla konsoli porównać tekst, strumień błędów i kody wyjścia. |
| 3. Serwer | [Web](../../OpenBullet2.Web/OpenBullet2.Web.csproj) zależy od Core. Zdefiniować kontrakty OpenAPI dla zachowanych funkcji, np. ustawień użytkownika. Osobno zinwentaryzować zdarzenia SignalR. Zwykły WebSocket nie gwarantuje zgodności z klientem SignalR. | Testy kontraktowe obejmują statusy HTTP, nazwy pól JSON, brak uprawnień, niezależność danych użytkowników i zgodność komunikatów z klientem. |
| 4. Przeglądarka | [Angular 17](../../openbullet2-web-client/package.json) zachować w pierwszym wydaniu. Jeśli cały interfejs ma powstawać w Javie, po ustabilizowaniu API zastąpić widoki stronami renderowanymi na serwerze, zaczynając od ustawień. | Porównać te same scenariusze użytkownika w obu wersjach. Sprawdzić dostępność z klawiatury, lokalizację i różnicę między milisekundami klienta a czasem serwera. |
| 5. Pulpit | [Native](../../OpenBullet2.Native/OpenBullet2.Native.csproj) to WPF na Windows. Zaprojektować widoki JavaFX współdzielące model z Core. Zacząć od jednego ekranu ustawień. | Na Windows sprawdzić zapis i odczyt ustawień, skalowanie, nawigację klawiaturą i uruchomienie pakietu na czystym systemie. |
| 6. Wydania | `OpenBullet2.Updater.Core`, `OpenBullet2.Web.Updater` i `OpenBullet2.Native.Updater` tworzą niezależną rodzinę. Analizę testów można zacząć po etapie 1. Ostateczny format paczek zależy od serwera i klienta desktopowego. Uwzględnić CI, kontenery, skrypty i licencję MIT. Wycofać zbędne narzędzia natywne z nowej dystrybucji. | Sprawdzić podpisy i sumy kontrolne, instalację, aktualizację, przerwanie operacji i powrót do poprzedniej wersji bez utraty ustawień. Pakiet docelowy działa bez .NET. |

## 3. Przełączenie i powrót do poprzedniej wersji

1. Dla każdej części prowadzić rejestr obejmujący źródło C#, decyzję, moduł docelowy, odpowiadające testy, odpowiedzialną osobę i zaakceptowane odstępstwa. Po pilotażu oszacować kolejne partie na podstawie liczby kontraktów i rzeczywistych rozbieżności. Sama liczba plików nie pozwala określić terminu.
2. Przed przełączeniem wykonać próbę na kopii danych. Na czas właściwego przejścia wstrzymać zapisy, zachować sprawdzoną kopię bazy i ustawień, a import wykonać do oddzielnego pliku. Tylko jedna wersja może przyjmować zapisy.
3. Jeśli kontrola integralności, uprawnień lub zgodności się nie powiedzie, wrócić do poprzedniej wersji i jej bazy przed otwarciem zapisów. Po wznowieniu zapisów wymagane jest uzgodnienie nowych danych. Przywrócenie samej starej kopii utraciłoby zmiany.
4. Wycofać stare artefakty dopiero po próbie odtworzenia, akceptacji różnic funkcjonalnych i udanym wydaniu na czystym środowisku. W raporcie rozdzielić testy przeniesione, zastąpione, pominięte i niewykonane.
