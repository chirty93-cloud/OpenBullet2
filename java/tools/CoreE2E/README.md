# Lokalne testy procesowe Core

Uruchom w katalogu repozytorium na Linuksie x64 z układem katalogów Debiana, systemowym /usr/bin/python3, Bubblewrap obsługującym --disable-userns oraz dostępnymi przestrzeniami nazw użytkownika, JDK 27, .NET SDK 10, Pythonem 3.10+, bash i libseccomp 2. Wymagane są lokalne kopie dystrybucji Maven Wrapper, zależności Maven i pakietów NuGet dla projektów EmptyCore i CoreE2E. Skrypt nie przyjmuje profilu ani bazy użytkownika.

```bash
set -o pipefail
log=$(mktemp --suffix=.jsonl)
echo "$log"
java/tools/CoreE2E/test.sh | tee "$log"
```

Skrypt buduje projekty z lokalnych pakietów, sprawdza reakcję na brak Bubblewrap, odmowę utworzenia przestrzeni nazw i przerwanie podczas startu, a logi kompilacji i testów uruchamiania kieruje do stderr. Sam przebieg można powtórzyć po kompilacji przez `python3 -I java/tools/CoreE2E/run.py`. Kod wyjścia 0 i ostatnie zdarzenie `complete` z `cleaned=true` oznaczają sukces. Kod 1 procesu potomnego jest oczekiwany przy celowym uszkodzeniu danych. Obserwator weryfikuje także odpowiedź JSON.

## Zakres

1. Generator EmptyCore stosuje migracje EF Core z projektu C#. Obserwator SQLite sprawdza każdą wersję pośrednią, wznowienie migracji, integralność stron i klucze obce.
2. Projekt CoreE2E kompiluje oryginalne serwisy ustawień i ścieżek C# wraz z ich modelami. Osobne procesy zapisują profil, zmieniają język i kanał aktualizacji w Javie, ponownie wczytują profil w C#, przywracają zaszyfrowaną kopię i porównują dokumenty. Kontrola widoków Web wykrywa ujawnienie prywatnego znacznika.
3. Java tworzy szyfrowaną kopię SQLite z syntetycznym rekordem bez danych logowania. Test sprawdza odrzucenie uszkodzonej kopii, odtworzenie po utracie pliku i ponowne odtworzenie po uszkodzeniu bazy.
4. Spakowane CLI sprawdza siedem tabel dla konfiguracji Native i Web, eksportuje Markdown, HTML i PDF oraz weryfikuje historię przed i po jej modyfikacji. Obserwator porównuje zawartość bazy przed i po diagnostyce, sprawdza wykrycie wartości poza Int32 i ponowne działanie obu konfiguracji po odzyskaniu.

## Izolacja i obserwacja

Kompilacja z lokalnych pamięci podręcznych odbywa się na hoście. Następnie `run.py` uruchamia wyłącznie `worker.py` i jego procesy w Bubblewrap. Brak wymaganych mechanizmów kończy test błędem. Nie ma trybu zastępczego z dostępem do katalogów użytkownika.

- Nowy korzeń jest tylko do odczytu. Lista montowań obejmuje środowiska uruchomieniowe, biblioteki systemowe, czcionki, dane lokalizacji i wybrane artefakty testowe. Katalog domowy hosta, reszta repozytorium i pliki profilu są poza widokiem procesów.
- Prywatne `/tmp` ma limit 512 MiB. Test tworzy w nim katalog o nazwie identycznej jak tymczasowy katalog kontrolny hosta. Po zakończeniu obserwator sprawdza, czy znacznik hosta i lista plików pozostały bez zmian. Proces testowy sprawdza też flagi montowań tylko do odczytu.
- Procesy mają prywatne przestrzenie PID, IPC i sieci, własne `/proc` i minimalne `/dev`. Filtr seccomp blokuje tworzenie gniazd poza AF_UNIX oraz io_uring. Test sprawdza odmowę dla IPv4 i IPv6. Izolacja wykorzystuje jądro hosta.
- Zdarzenia wychodzą przez potok. Zapis pliku JSONL wykonuje `tee` na hoście. Zdarzenie `complete` dodaje proces nadrzędny dopiero po zakończeniu Bubblewrap i sprawdzeniu znacznika. W razie błędu uruchomienia lub testu wysyła `failed`. [Panel JavaFX](../../../docs/migracja-java-27/DESKTOP.md#monitor-testów-e2e-core) może obserwować ten plik podczas pracy.

Strumień JSONL zawiera potwierdzenia etapów z C# (`core`), Javy (`java`) oraz wyniki niezależnych kontroli, kody zakończenia i czasy procesów (`observer`). Nie zawiera treści profilu ani danych rekordów. Test obejmuje usługi Core i tryby diagnostyczne CLI. Nie uruchamia serwera HTTP, interfejsu WPF, logowania ani wykonawcy zadań.

## Sterowanie z pulpitu

Po zbudowaniu zestawu ustaw `OPENBULLET_CORE_E2E` na pełną ścieżkę tego zaufanego katalogu i uruchom pulpit z tego środowiska. [Monitor JavaFX](../../../docs/migracja-java-27/DESKTOP.md#monitor-testów-e2e-core) wywołuje `/usr/bin/python3 -I` z ustaloną ścieżką do `run.py`. Przy przerwaniu wysyła SIGTERM do własnego procesu. Uruchamiający skrypt kończy Bubblewrap, czeka na zamknięcie potoków i usuwa katalog kontrolny. Zdarzenie `cancelled` oznacza przerwany przebieg. Kod 130 z programu uruchamiającego sygnalizuje obsłużone anulowanie. Dzienniki i raporty pozostają w profilu pulpitu, poza sandboxem.

## Zasoby i porównania

Obserwator w sandboxie odczytuje z `/proc` statystyki wyłącznie uruchomionego procesu. Pierwsza próbka następuje po około 50 ms, następne co około 200 ms. Po czterech sekundach częstotliwość publikowania zdarzeń spada do jednego na dziesięć sekund. Obliczanie maksimum trwa do zakończenia procesu. Zdarzenie próbki zawiera `cpuMs`, `cpuPercent` i `rssKiB`. W zdarzeniu zakończenia `cpuMs` pochodzi z różnicy odczytów `getrusage(RUSAGE_CHILDREN)` przed i po procesie. Pole `peakKiB` oznacza najwyższą próbkę RSS lub null. Pomiary wykluczają sam pulpit, obserwatora i kompilację na hoście. [Harmonogram i porównania](../../../docs/migracja-java-27/DESKTOP.md#porównania-i-harmonogram-e2e) obsługuje JavaFX.
