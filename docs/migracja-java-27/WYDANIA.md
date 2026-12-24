# Wydania pulpitu JavaFX

## Testy przed wydaniem

[Java 27 values](../../.github/workflows/java-values.yml) buduje instalatory na Windows i Ubuntu x64. W zadaniach z językiem angielskim [test instalatorów](../../java/tools/verify_desktop_install.py) działa na jednorazowych maszynach GitHub. Nie uruchamiaj go na komputerze użytkownika. Na Ubuntu bez pulpitu CI przygotowuje katalog menu XDG wymagany przez skrypt instalatora.

1. CI buduje wersję bazową 0.1.0 z przypiętego commitu `565fd899` i wersję 0.1.1 z bieżących źródeł. CI sprawdza sumy obu plików.
2. CI instaluje starszy pakiet przez Windows Installer lub APT i uruchamia zainstalowaną aplikację bez Javy w PATH. Test JavaFX działa bez ekranu.
3. Do pustego profilu trafiają przykładowe ustawienia JSON, dwa motywy, historia zaszyfrowana przez starszą wersję, testowa baza SQLite i plik z polskimi znakami.
4. Po aktualizacji CI wymaga jednej zarejestrowanej wersji, poprawnej wersji w konfiguracji programu, działającej prywatnej JVM i poprawnej lokalizacji profilu. Linux zachowuje katalog, a [akcja MSI](../../java/tools/migrate_profile.cpp) przenosi profil poza katalog instalacyjny wersji 0.1.0 na Windows. Porównuje ścieżki i SHA-256 wszystkich plików profilu.
5. Po odinstalowaniu CI ponownie porównuje profil i sprawdza usunięcie programu, jego JVM i rejestracji pakietu. Dopiero wtedy udostępnia instalator.

Test potwierdza zachowanie bajtów. Nie sprawdza odszyfrowania starej historii przez nową wersję ani interakcji z kreatorem i skrótami. Przed aktualizacją rzeczywistych danych wykonaj kopię profilu.

Przy następnym wydaniu zwiększ [wersję instalatora](../../java/openbullet-desktop-settings/installer-version.txt) niezależnie od wersji Maven. Zaktualizuj przypięty commit i nazwę kroku w CI, stałą `PREVIOUS` w teście oraz [instrukcję instalacji](DESKTOP.md). Zachowaj UUID aktualizacji MSI, nazwę pakietu DEB i ścieżki profilu.

## Przygotowanie GitHub Actions

[Desktop release](../../.github/workflows/desktop-release.yml) wymaga obecności procesu na domyślnej gałęzi oraz w wydawanym commicie. Administrator musi chronić tagi `desktop-v*` przed zmianą i usuwaniem, ograniczyć ich tworzenie do osób wydających oraz skonfigurować poniższe środowiska. W każdym dopuść wyłącznie tagi wydaniowe, wyznacz recenzentów i wyłącz samodzielne zatwierdzanie. Sama nazwa środowiska nie wymusza recenzji.

| Środowisko | Sekrety | Zmienne środowiska GitHub |
| --- | --- | --- |
| desktop-windows-signing | `DESKTOP_PFX_BASE64` (PFX z kluczem prywatnym w Base64), `DESKTOP_PFX_PASSWORD` | `DESKTOP_CERT_THUMBPRINT` (40 cyfr szesnastkowych bez spacji) |
| desktop-manifest-signing | `DESKTOP_GPG_KEY` (prywatny klucz ASCII Armor), `DESKTOP_GPG_PASSPHRASE` | `DESKTOP_GPG_FINGERPRINT` (40 znaków 0–9 i A–F) |
| desktop-publish | brak | `DESKTOP_PUBLICATION_ENABLED=true` dopiero po włączeniu obowiązkowej recenzji |

Użyj certyfikatu do podpisywania kodu z zaufanym łańcuchem. Wariant PFX wymaga eksportowalnego klucza. Certyfikat sprzętowy wymaga dostosowania kroku SignTool do dostawcy. Udostępnij publiczny klucz GPG i jego odcisk niezależnym, zaufanym kanałem.

## Procedura wydania

1. Wybierz udane uruchomienie `Java 27 values` typu push z obu instalatorami. Sprawdź commit, a następnie utwórz na nim chroniony tag odpowiadający wersji instalatora, np. `desktop-v0.1.1`.
2. Uruchom proces dla tego tagu z identyfikatorem liczbowym z adresu uruchomienia CI. Przykład przygotowuje szkic.

   ```sh
   gh workflow run desktop-release.yml --ref desktop-v0.1.1 -f run_id="$RUN_ID" -f publish=false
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
Get-AuthenticodeSignature .\OpenBulletDesktop-0.1.1-windows-x64.msi | Format-List Status,SignerCertificate,TimeStamperCertificate
```
