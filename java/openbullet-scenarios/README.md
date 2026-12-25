# openbullet-scenarios

Biblioteka zapisuje i odczytuje syntetyczne osie dostępności z [openbullet-simulation](../openbullet-simulation/README.md). [Edytor JavaFX](../../docs/migracja-java-27/DESKTOP.md#scenariusze) korzysta z tych samych klas. Moduł nie wymaga JavaFX ani bazy danych.

## Wersje JSON

| Wersja | Zapis czasu w sekundach | Przykład |
|---|---|---|
| 1 | Nieujemna liczba całkowita | [Dziennik audytowy](examples/audit-v1.json) |
| 2 | Tekst dziesiętny z opcjonalną kropką i maksymalnie dziewięcioma cyframi po niej | [Dostępność usługi](examples/service-v2.json) |

Obie wersje definiuje [JSON Schema 2020-12](src/main/resources/scenario.schema.json). To kontrakty syntetycznych scenariuszy w Javie. Wersja dotyczy formatu pliku. Zapis zawsze tworzy nowy dokument v2. Wczytanie v1 nie zmienia źródła.

[ScenarioJson](src/main/java/org/openbullet/scenarios/ScenarioJson.java) sprawdza pola i typy strumieniowo w trybie ścisłym Gson. Odrzuca nieznane wersje, nieznane lub powtórzone pola, wartości null, notację wykładniczą oraz nadmiarowe dane po obiekcie. Dodatkowe reguły domenowe wymagają dodatniego czasu trwania, przesunięć rosnących ściśle od zera lub później do końca okresu z wyłączeniem jego granicy i wartości mieszczących się w nieujemnym zakresie `Duration`. Brak odczytów oznacza nieznany stan.

[ScenarioStore](src/main/java/org/openbullet/scenarios/ScenarioStore.java) odczytuje zwykły plik UTF-8 do 1 MiB i najwyżej 4096 odczytów. Przy zapisie najpierw tworzy kompletny plik tymczasowy w katalogu docelowym, następnie publikuje go pod nową nazwą przez dowiązanie twarde i usuwa nazwę tymczasową. Katalog musi obsługiwać dowiązania twarde. Istniejące pliki pozostają bez zmian.

## Przykład w Javie

```java
var source = ScenarioStore.read(Path.of("examples/audit-v1.json"));
var result = new TimelineSimulation().evaluate(source.scenario());
ScenarioStore.saveAs(Path.of("audit-v2.json"), source.scenario());
```

W katalogu `java` uruchom `./mvnw -B -pl openbullet-scenarios -am clean verify` na JDK 27. Na Windows użyj `mvnw.cmd`.

## Edycja i biblioteka

`ScenarioTimeline.segments` dzieli oś na przedziały domknięte z lewej. Przed pierwszym odczytem wstawia stan `UNKNOWN` z indeksem −1. Ten przedział nie ma odczytu do usunięcia. `edit` z indeksem −1 wstawia nowy odczyt, a z indeksem istniejącego odczytu zmienia jego czas lub stan. Wynikiem jest nowy scenariusz z uporządkowanymi odczytami.

`ScenarioLibrary` udostępnia `names`, `add` i `load` w jednym katalogu. Nazwa ma od 1 do 64 znaków, zaczyna się literą lub cyfrą i może zawierać spacje wewnętrzne, łączniki i podkreślenia. Rozszerzenie JSON dodaje biblioteka. Pulpit rozdziela zapisy użytkownika i kopie wejść do raportów w osobnych katalogach.

## Kontrola biblioteki

`ScenarioAudit.inspect` pobiera posortowaną listę nazw z `ScenarioLibrary.names()` i wczytuje po jednym scenariuszu. Dla każdego poprawnego pliku wykonuje lokalną ocenę `TimelineSimulation`. Pojedynczy błąd odczytu ani nieobsługiwana wersja nie przerywają kontroli. Lista nazw jest ustalona na początku, treść plików jest odczytywana na bieżąco. W pamięci pozostają podsumowania wpisów. Licznik postępu obejmuje także błędy. Anulowanie między plikami zgłasza `CancellationException`.
