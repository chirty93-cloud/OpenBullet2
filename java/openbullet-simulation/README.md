# openbullet-simulation

Moduł ocenia ciągłość działania zabezpieczeń na syntetycznej osi czasu. Działa w pamięci, używa tylko `java.base` i nie otwiera plików ani połączeń. Stan wejściowy opisuje dostępność mechanizmu ochronnego. Wynik nie potwierdza skuteczności zabezpieczeń rzeczywistej usługi.

## Kontrakty

- [ControlScenario](src/main/java/org/openbullet/simulation/ControlScenario.java) przechowuje rodzaj kontroli, czas symulacji, limit jednej przerwy i niemutowalną kopię odczytów. Dostępne kontrole to blokada konta, ograniczanie ruchu, dziennik audytowy i dostępność usługi.
- [ControlSimulation](src/main/java/org/openbullet/simulation/ControlSimulation.java) przyjmuje scenariusz i zwraca [SimulationResult](src/main/java/org/openbullet/simulation/SimulationResult.java). Wynik podaje czasy trzech stanów, najdłuższą potwierdzoną przerwę, limit oraz ocenę.
- [TimelineSimulation](src/main/java/org/openbullet/simulation/TimelineSimulation.java) przechodzi przez odczyty jeden raz. Nie korzysta z zegara systemowego i nie czeka na upływ symulowanego czasu.

## Przykład

Poniższy przykład działa w JShell na JDK 27 po zbudowaniu modułu.

```java
import java.time.Duration;
import java.util.List;
import org.openbullet.simulation.*;
import org.openbullet.simulation.ControlScenario.*;
import static org.openbullet.simulation.ControlScenario.Health.*;

var input = new ControlScenario(Control.AUDIT_LOGGING,
    Duration.ofMinutes(10), Duration.ofMinutes(2),
    List.of(new Reading(Duration.ZERO, AVAILABLE),
            new Reading(Duration.ofMinutes(3), UNAVAILABLE),
            new Reading(Duration.ofMinutes(5), AVAILABLE)));
ControlSimulation simulation = new TimelineSimulation();
var result = simulation.evaluate(input);
result.verdict()
```

Dziennik działał przez osiem minut. Przerwa trwała dokładnie dwie minuty i mieści się w limicie, więc wynik to `PASSED`.

## Reguły czasu i oceny

Odczyty muszą mieć ściśle rosnące przesunięcia w przedziale `[0, horizon)`. Każdy stan obowiązuje do kolejnego odczytu albo do końca scenariusza. Czas przed pierwszym odczytem ma stan `UNKNOWN`. Pusta lista oznacza brak danych przez cały okres. Kolejne odczyty `UNAVAILABLE` tworzą jedną przerwę. Stan `UNKNOWN` rozdziela potwierdzone przerwy.

| Warunek w kolejności oceny | Wynik |
|---|---|
| Potwierdzona przerwa przekracza limit, nawet gdy część danych jest nieznana | `FAILED` |
| Brak potwierdzonego przekroczenia i co najmniej jeden nieznany przedział | `INCONCLUSIVE` |
| Pełne pokrycie i wszystkie przerwy w limicie | `PASSED` |

## Budowanie i testy

Uruchom w katalogu `java` na JDK 27. Na Windows użyj `mvnw.cmd`.

```sh
./mvnw -B -pl openbullet-simulation clean verify
jshell --class-path openbullet-simulation/target/openbullet-simulation-0.1.0-SNAPSHOT.jar
```

[Testy](src/test/java/org/openbullet/simulation/TimelineSimulationTest.java) obejmują między innymi wszystkie 243 kombinacje pięciu kolejnych stanów, granice czasowe, brak odczytów, trwałość danych wejściowych i precyzję nanosekundową.

## Porównanie równoległych osi

`ParallelSimulation.evaluate(List.of(a, b, c))` analizuje co najmniej dwa scenariusze od zera do końca najkrótszego z nich. Wszystkie zmiany z tym samym przesunięciem wchodzą w życie jednocześnie. Wyniki pojedynczych osi dotyczą tego samego skróconego przedziału. Oryginały pozostają bez zmian.

- `allAvailable` sumuje czas, kiedy wszystkie stany były znane i dostępne.
- `anyUnavailable` sumuje czas, kiedy co najmniej jeden stan był niedostępny. Nakładające się przerwy liczą się raz, również przy niepełnych danych na innych osiach.
- `unresolved` obejmuje pozostały czas. Suma trzech kategorii jest równa czasowi wspólnego okna.

Każda oś jest porównywana z pierwszą. `Comparison.observed` obejmuje tylko czas znany na obu osiach danej pary. Zysk oznacza dostępność przy niedostępnej osi odniesienia, strata oznacza sytuację odwrotną. Różnica w punktach procentowych wynosi `100 × (zysk − strata) / observed`. Przy zerowym pokryciu metoda `deltaPoints()` zwraca pusty `Optional`. Obliczenia zachowują nanosekundy, a procenty są zaokrąglane do dwóch miejsc.
