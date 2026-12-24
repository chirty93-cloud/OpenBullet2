# Wydania pulpitu JavaFX

## Testy przed wydaniem

[Java 27 values](../../.github/workflows/java-values.yml) buduje instalatory na Windows i Ubuntu x64. W zadaniach z językiem angielskim [test instalatorów](../../java/tools/verify_desktop_install.py) działa na jednorazowych maszynach GitHub. Nie uruchamiaj go na komputerze użytkownika. Na Ubuntu bez pulpitu CI przygotowuje katalog menu XDG wymagany przez skrypt instalatora.

1. CI buduje wersje 0.1.0 z commitu `565fd899`, 0.1.1 z `fbb2e12e` i 0.1.2 z bieżących źródeł. Sprawdza sumy trzech plików.
2. CI instaluje starszy pakiet przez Windows Installer lub APT i uruchamia zainstalowaną aplikację bez Javy w PATH. Test JavaFX działa bez ekranu.
3. Do pustego profilu trafiają przykładowe ustawienia JSON, dwa motywy, historia zaszyfrowana przez starszą wersję, testowa baza SQLite i plik z polskimi znakami.
4. CI przechodzi z 0.1.0 do 0.1.1. Następnie wymusza błąd po instalacji 0.1.2, sprawdza automatyczny powrót do 0.1.1 i ponawia aktualizację. Po obu próbach porównuje zawartość profilu. W CI używane są lokalne pakiety z bieżącego przebiegu, bez kluczy wydawcy.
5. Po aktualizacji CI wymaga jednej zarejestrowanej wersji, poprawnej wersji w konfiguracji programu, działającej prywatnej JVM i poprawnej lokalizacji profilu. Linux zachowuje katalog, a [akcja MSI](../../java/tools/migrate_profile.cpp) przenosi profil poza katalog instalacyjny wersji 0.1.0 na Windows. Porównuje ścieżki i SHA-256 wszystkich plików profilu.
6. Po odinstalowaniu CI ponownie porównuje profil i sprawdza usunięcie programu, jego JVM i rejestracji pakietu. Dopiero wtedy udostępnia instalator.

Test potwierdza zachowanie bajtów. Nie sprawdza odszyfrowania starej historii przez nową wersję ani interakcji z kreatorem i skrótami. Przed aktualizacją rzeczywistych danych wykonaj kopię profilu.

Przy następnym wydaniu zwiększ [wersję instalatora](../../java/openbullet-desktop-settings/installer-version.txt) niezależnie od wersji Maven. Zaktualizuj przypięty commit i nazwę kroku w CI, stałą `STABLE` w teście oraz [instrukcję instalacji](DESKTOP.md). Zachowaj UUID aktualizacji MSI, nazwę pakietu DEB i ścieżki profilu.

## Przygotowanie GitHub Actions

[Desktop release](../../.github/workflows/desktop-release.yml) wymaga obecności procesu na domyślnej gałęzi oraz w wydawanym commicie. Administrator musi chronić tagi `desktop-v*` przed zmianą i usuwaniem, ograniczyć ich tworzenie do osób wydających oraz skonfigurować poniższe środowiska. W każdym dopuść wyłącznie tagi wydaniowe, wyznacz recenzentów i wyłącz samodzielne zatwierdzanie. Sama nazwa środowiska nie wymusza recenzji.

| Środowisko | Sekrety | Zmienne środowiska GitHub |
| --- | --- | --- |
| desktop-windows-signing | `DESKTOP_PFX_BASE64` (PFX z kluczem prywatnym w Base64), `DESKTOP_PFX_PASSWORD` | `DESKTOP_CERT_THUMBPRINT` (40 cyfr szesnastkowych bez spacji) |
| desktop-manifest-signing | `DESKTOP_GPG_KEY` (prywatny klucz ASCII Armor), `DESKTOP_GPG_PASSPHRASE` | `DESKTOP_GPG_FINGERPRINT` (40 znaków 0–9 i A–F) |
| desktop-publish | brak | `DESKTOP_PUBLICATION_ENABLED=true` dopiero po włączeniu obowiązkowej recenzji |

Użyj certyfikatu do podpisywania kodu z zaufanym łańcuchem. Wariant PFX wymaga eksportowalnego klucza. Certyfikat sprzętowy wymaga dostosowania kroku SignTool do dostawcy. Udostępnij publiczny klucz GPG i jego odcisk niezależnym, zaufanym kanałem.

## Procedura wydania

1. Wybierz udane uruchomienie `Java 27 values` typu push z obu instalatorami. Sprawdź commit, a następnie utwórz na nim chroniony tag odpowiadający wersji instalatora, np. `desktop-v0.1.2`.
2. Uruchom proces dla tego tagu z identyfikatorem liczbowym z adresu uruchomienia CI. Przykład przygotowuje szkic.

   ```sh
   gh workflow run desktop-release.yml --ref desktop-v0.1.2 -f run_id="$RUN_ID" -f publish=false
   ```

3. Przed zatwierdzeniem podpisów sprawdź źródła i zgodność tagu z CI. SignTool podpisuje MSI algorytmem SHA-256 ze znacznikiem czasu i weryfikuje podpis. Następnie GPG podpisuje wspólny wykaz SHA-256 gotowego MSI i DEB. Pakiet DEB pozostaje bez podpisu wewnętrznego.
4. Sprawdź cztery pliki szkicu i opis zmian. Domyślnie proces kończy się szkicem. Aby skorzystać z automatycznej publikacji po akceptacji, wybierz `publish=true` już na początku tego przebiegu. Zatwierdź etap `desktop-publish` dopiero po kontroli szkicu. Proces nie zastępuje istniejącego wydania i nie ustawia go jako najnowszego wydania całego repozytorium.

## Kontrola pobranych plików

Pobierz oba instalatory oraz `SHA256SUMS` i `SHA256SUMS.asc` do jednego katalogu. Zaimportuj zaufany klucz publiczny do GPG. Sprawdź odcisk podpisującego i przerwij przy niezgodności.

```sh
gpg --verify SHA256SUMS.asc SHA256SUMS
sha256sum --check SHA256SUMS
```

Na Windows sprawdź również status `Valid` i wystawcę podpisu MSI.

```powershell
Get-AuthenticodeSignature .\OpenBulletDesktop-0.1.2-windows-x64.msi | Format-List Status,SignerCertificate,TimeStamperCertificate
```

## Aktualizacja i odzyskiwanie

[Sprawdzanie wydań](../../java/openbullet-desktop-settings/src/main/java/org/openbullet/desktop/DesktopUpdates.java) pobiera przez HTTPS do 100 ostatnich wydań publicznych z GitHub API (limit 2 MiB). Wybiera największą nowszą wersję liczbową `desktop-vX.Y.Z` z instalatorem dla systemu, wykazem sum i podpisem. Pomija szkice. Zapytanie nie zawiera danych profilu. GitHub widzi adres IP i identyfikator programu. Błąd sieci lub limit API nie blokuje startu. Obecność pliku podpisu w metadanych nie gwarantuje jego poprawności.

[Zewnętrzne narzędzie](../../java/tools/update_desktop.py) wymaga Pythona 3.11+, programu `gpgv` i sąsiedniego pliku [desktop_runtime.py](../../java/tools/desktop_runtime.py) z tego samego zaufanego commitu. Na Linuksie potrzebny jest dostęp do `sudo dpkg`. Uruchom skrypt jako użytkownik pulpitu. Na Windows obsługuje domyślną instalację MSI użytkownika. Nie używaj dla wersji 0.1.0, której deinstalator może skasować profil.

1. Zamknij pulpit i wykonaj kopię profilu. Na Linuksie uzgodnij aktualizację z innymi użytkownikami, ponieważ pakiet jest systemowy, a blokada narzędzia dotyczy bieżącego użytkownika.
2. Przygotuj dedykowany plik `desktop.gpg` zawierający wyłącznie zaufany klucz wydawcy. Zweryfikuj pełny odcisk niezależnym kanałem, a następnie wyeksportuj klucz przez `gpg --output desktop.gpg --export ODCISK`. Każdy klucz w tym pliku będzie zaufany.
3. Dla każdej wersji umieść instalator dla swojej platformy, `SHA256SUMS` i `SHA256SUMS.asc` w oddzielnym katalogu, np. `releases/0.1.1/` i `releases/0.1.2/`. Zachowaj obydwa zestawy do zakończenia operacji. Poniższe przykłady wymagają podpisanych wydań obu wersji. Same artefakty CI nie wystarczą.
4. Z katalogu repozytorium wykonaj polecenie instalacji.

```sh
python java/tools/update_desktop.py apply 0.1.1 0.1.2 releases desktop.gpg
```

Skrypt weryfikuje podpisy i sumy tymczasowych kopii obu pakietów przed zmianami. Sprawdza obecną wersję i uruchamia jej test na osobnych danych. Zapisuje wersje i sumy w `~/.openbullet-desktop-update/pending.json`. Po instalacji sprawdza rejestrację, wersję programu, prywatną JVM, JavaFX, SQLite i szyfrowanie. Jeśli instalacja lub test zawiedzie, próbuje przywrócić i sprawdzić poprzednią wersję. Na Windows najpierw usuwa zarejestrowany nowy MSI, na Linuksie instaluje starszy DEB przez dpkg. Nie cofa zmian w dokumentach użytkownika ani schemacie bazy. Błąd aktualizacji oznacza niezerowy kod wyjścia również po udanym przywróceniu.

Jeśli proces został przerwany lub przywrócenie się nie powiodło, zamknij aplikację i ponownie użyj dokładnie tych samych pakietów po usunięciu przyczyny awarii.

```sh
python java/tools/update_desktop.py recover 0.1.1 0.1.2 releases desktop.gpg
```

Odzyskiwanie wymaga zgodności podpisów i sum z dziennikiem. Narzędzie odmawia zastąpienia innej zarejestrowanej wersji. Dziennik znika po pomyślnym teście instalacji lub przywrócenia. Bezpośrednie uruchomienie MSI lub APT poza narzędziem omija tę procedurę.
