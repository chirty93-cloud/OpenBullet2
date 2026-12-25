# Lokalne testy procesowe Core

Uruchom w katalogu repozytorium na Linuksie x64 z JDK 27, .NET SDK 10, Pythonem 3.10+, bash i libseccomp 2. Wymagane są lokalne kopie dystrybucji Maven Wrapper, zależności Maven i pakietów NuGet dla projektów EmptyCore i CoreE2E. Skrypt nie przyjmuje profilu ani bazy użytkownika.

```bash
set -o pipefail
java/tools/CoreE2E/test.sh | tee /tmp/core-e2e.jsonl
```

Skrypt buduje projekty z lokalnych pakietów i kieruje logi kompilacji do stderr. Sam przebieg można powtórzyć po kompilacji przez `python3 -I java/tools/CoreE2E/run.py`. Kod wyjścia 0 i ostatnie zdarzenie `complete` z `cleaned=true` oznaczają sukces. Kod 1 procesu potomnego jest oczekiwany przy celowym uszkodzeniu danych. Obserwator weryfikuje także odpowiedź JSON.

## Zakres

1. Generator EmptyCore stosuje migracje EF Core z projektu C#. Obserwator SQLite sprawdza każdą wersję pośrednią, wznowienie migracji, integralność stron i klucze obce.
2. Projekt CoreE2E kompiluje oryginalne serwisy ustawień i ścieżek C# wraz z ich modelami. Osobne procesy zapisują profil, zmieniają język i kanał aktualizacji w Javie, ponownie wczytują profil w C#, przywracają zaszyfrowaną kopię i porównują dokumenty. Kontrola widoków Web wykrywa ujawnienie prywatnego znacznika.
3. Java tworzy szyfrowaną kopię SQLite z syntetycznym rekordem bez danych logowania. Test sprawdza odrzucenie uszkodzonej kopii, odtworzenie po utracie pliku i ponowne odtworzenie po uszkodzeniu bazy.
4. Spakowane CLI sprawdza siedem tabel dla konfiguracji Native i Web, eksportuje Markdown, HTML i PDF oraz weryfikuje historię przed i po jej modyfikacji. Obserwator porównuje zawartość bazy przed i po diagnostyce, sprawdza wykrycie wartości poza Int32 i ponowne działanie obu konfiguracji po odzyskaniu.

## Izolacja i obserwacja

Po kompilacji proces testowy zakłada filtr seccomp dziedziczony przez procesy potomne. Blokuje tworzenie gniazd poza AF_UNIX oraz io_uring. Sprawdza odmowę dla IPv4 i IPv6 przed uruchomieniem testów. Brak obsługi filtra kończy test błędem. Każdy przebieg używa prywatnego katalogu tymczasowego, osobnego HOME i ograniczonego zestawu zmiennych środowiska. To izolacja danych testowych i gniazd IP. Procesy nadal mają uprawnienia użytkownika do systemu plików oraz dostęp do lokalnego IPC.

Strumień JSONL zawiera potwierdzenia etapów z C# (`core`), Javy (`java`) oraz wyniki niezależnych kontroli, kody zakończenia i czasy procesów (`observer`). Nie zawiera treści profilu ani danych rekordów. Test obejmuje usługi Core i tryby diagnostyczne CLI. Nie uruchamia serwera HTTP, interfejsu WPF, logowania ani wykonawcy zadań.
