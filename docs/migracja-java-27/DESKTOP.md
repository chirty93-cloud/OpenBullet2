# Ustawienia wyglądu w JavaFX

[openbullet-desktop-settings](../../java/openbullet-desktop-settings) to samodzielny ekran ustawień działający lokalnie bez SQLite. Wykorzystuje [wspólny model Web i Desktop](CORE.md#ustawienia-web-i-desktop-bez-sqlite). Poniższy zrzut przedstawia polski interfejs z przykładowym motywem Ocean.

![Podgląd motywu Ocean, palety i ustawień edytora](podglad-javafx.png)

## Uruchomienie

Użyj JDK 27 i środowiska graficznego. W katalogu `java` uruchom `./mvnw -B -pl openbullet-desktop-settings -am clean verify` (Windows używa `mvnw.cmd`). Następnie przejdź do `openbullet-desktop-settings`. Możesz też rozpakować artefakt `desktop-settings-ubuntu-latest` lub `desktop-settings-windows-latest` z GitHub Actions i przejść do katalogu zawierającego `examples` i `target`. Biblioteki JavaFX są zależne od systemu i architektury.

```sh
java -Duser.language=pl --module-path target/lib --add-modules javafx.controls --enable-native-access=javafx.graphics -jar target/openbullet-desktop-settings-0.1.0-SNAPSHOT.jar examples
```

Dla wersji angielskiej użyj `-Duser.language=en`. Bez tej opcji obowiązuje język JVM. Ostatni argument to zaufany katalog danych z plikiem `OpenBulletSettings.json` i opcjonalnym podkatalogiem `Themes`. Domyślnie jest to `UserData` względem katalogu roboczego. Ekran nie przetwarza `appsettings.json`. Pracuj na kopii [przykładów](../../java/openbullet-desktop-settings/examples), jeśli zamierzasz zapisywać zmiany.

## Podgląd i zapis

1. Wybierz Ocean lub Sand. Przełącznik podglądu CSS porównuje kolory wybranego motywu z lokalną paletą Desktop. Zatrzymaj wskaźnik na próbce, aby poznać nazwę pola. Przyciski wewnątrz przykładowego okna ilustrują kolory.
2. Zmień zawijanie wierszy. Tab przenosi fokus, F5 ponownie wczytuje plik i odrzuca niezapisane zmiany. Przy mniejszym oknie zawartość można przewijać.
3. Kliknij **Zapisz ustawienia** lub użyj Ctrl+S. Zapis obejmuje wybór motywu i zawijanie. Przełącznik podglądu działa tylko w bieżącym oknie. [CustomizationStore](../../java/openbullet-settings/src/main/java/org/openbullet/settings/CustomizationStore.java) zapisuje poprzednie cztery pola wyglądu w lokalnym pliku `CustomizationSettings.web.bak.json` bez szyfrowania. Zapis nie zmienia plików CSS. Unikaj równoległych zapisów z innych procesów.

Brak dokumentu daje domyślne wartości w pamięci. Uszkodzony JSON blokuje zapis do czasu poprawienia pliku i odświeżenia. Przy braku motywu pozostaje paleta lokalna. Błędny kolor jest zastępowany wartością domyślną z komunikatem o nazwie pola.

## Zakres zgodności

[Podgląd](../../java/openbullet-desktop-settings/src/main/java/org/openbullet/desktop/Appearance.java) pokazuje 18 kolorów lokalnych, nazwę motywu edytora i wartość krycia. Obsługuje zapis WPF z kanałem alfa na początku. Dla CSS rozpoznaje deklaracje kolorów `#RGB` i `#RRGGBB` z nazwą pola, np. `--background-main`, oraz aliasy `--primary-color`, `--primary-color-text`, `--surface-ground`, `--surface-card`, `--surface-border` i `--text-color`. Ostatnia rozpoznana deklaracja danego koloru wygrywa bez uwzględniania selektorów. Moduł nie wykonuje importów, nie pobiera obrazów i nie odtwarza całej kaskady CSS przeglądarki.

[Testy JavaFX](../../java/openbullet-desktop-settings/src/test/java/org/openbullet/desktop/DesktopSettingsTest.java) uruchamiają scenę w trybie Headless z renderowaniem programowym. Sprawdzają obie lokalizacje, zmianę motywu, zapis, F5, Tab i powiększony tekst. [Testy modelu](../../java/openbullet-desktop-settings/src/test/java/org/openbullet/desktop/AppearanceTest.java) obejmują paletę, brak bazy, zachowanie danych i błędy zapisu.
