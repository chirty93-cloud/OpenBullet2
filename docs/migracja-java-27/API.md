# Audyt API modułu rurilib-values

Zestawienie obejmuje **143 publiczne metody C#** z 28 typów w 27 plikach rewizji `6b244ac7`. Wliczono przeciążenia z katalogów `RuriLib/Extensions` (bez `ChromeOptionsExtensions`), `Functions/Conversion`, `Functions/Files`, `Functions/Time` oraz cztery klasy z `RuriLib/Helpers` i dwie z `OpenBullet2.Core/Extensions`. Liczby dotyczą wyłącznie tego wycinka repozytorium.

| Decyzja | Liczba metod C# | Znaczenie |
|---|---:|---|
| Odpowiednik w Javie | 128 | Obejmuje również zmienione i częściowe kontrakty opisane poniżej. |
| Bez zmiany | 7 | Przekaż tę samą wartość lub referencję. |
| Niedozwolone | 6 | C# zawsze zgłasza wyjątek dla tych konwersji słownika. Java wyklucza je przez typy argumentów. |
| Automatycznie | 2 | Rejestr sam usuwa nieużywane klucze. Każdą pobraną blokadę nadal trzeba zamknąć. |

## Różnice istotne przy migracji

- **Typ wejściowy.** `DynamicConverter` dobiera konwersję według typu obiektu w chwili wywołania. Tabele pokazują rzeczywiste parametry JVM po usunięciu informacji o typach generycznych. Przykładowo `int` trafia do `toBoolean(long)`, a `float` do `toBoolean(double)`. Dla liczb całkowitych prawdą jest każda wartość niezerowa, dla zmiennoprzecinkowych tylko 1.
- **Kopie.** `Cloner.clone` kopiuje [obsługiwane obiekty danych](README.md#głębokie-kopiowanie-obiektów) przez refleksję. Reguły serializacji Newtonsoft.Json nie są stosowane. Do kopiowania elementów można przekazać `Cloner::clone`. `copyElements` działa leniwie. Dodatkowe metody Javy `CollectionExtensions.copyList` i `copyDictionary` tworzą kopię od razu.
- **Czas.** `parseUtc(String)` wymaga trzech cyfr milisekund i końcówki `Z`. Wersja z formatem dopuszcza też przesunięcie `zzz` i precyzję do siedmiu cyfr. Brakuje dowolnych wzorców .NET. Przy `9999-12-31T23:59:59.9999999Z` przeliczenie w C# przez `double` daje 253402300800000 ms, czyli początek roku 10000. Java obcina ułamek dokładnie do 253402300799999 ms. Test `keepsTheFinalTickInsideTheSupportedYearRange` utrwala tę decyzję.
- **Rozmiary.** Formatowanie najpierw zaokrągla do 15 cyfr znaczących z remisami do parzystej, potem do wskazanej liczby miejsc z remisami od zera. Po poprawce porównano 77 216 wyników z .NET 10 bez rozbieżności. Przypadek 131 072 032 bajtów przy 13 miejscach daje `1000.0002441406200 Mibit`.
- **Wyjątki.** `prettyPrint` używa nazw klas Javy. Łączy komunikaty od wyjątku zewnętrznego do przyczyny. Pomija wyjątki tłumione i kończy po napotkaniu ponownie tego samego obiektu.
- **Blokady.** Oczekiwanie w wątku można przerwać. Zwalnianie odbywa się przez `Lease.close()` w `try-with-resources`. Dodatkowe `KeyedLocker.activeKeyCount()` służy do obserwacji rejestru.
- **Dane wejściowe.** `GZip.unzip` wymaga limitu wyniku. [Opis modułu](README.md) podaje też ograniczenia dotyczące kodowania, tekstu, poprawności ścieżek i nazw plików.

## Powtarzanie kontroli

W katalogu repozytorium z JDK 27 uruchom poniższe polecenia. Na Windows użyj `.\mvnw.cmd`.

```sh
cd java
./mvnw -B clean verify
java tools/AuditApi.java
```

[AuditApi](../../java/tools/AuditApi.java) zestawia publiczne metody publicznych klas ze skompilowanymi wywołaniami w [kodzie testowym](../../java/rurilib-values/src/test/java/org/openbullet/rurilib/values). Pomija konstruktory i metody wygenerowane jako syntetyczne lub mostkowe. W badanej wersji każda ze 128 metod miała bezpośrednie odwołanie. Kontrola uwzględnia kod pomocniczy testów, pomija wywołania refleksyjne i pośrednie. Nie mierzy wykonanych gałęzi ani poprawności asercji.

## Mapa metod

Nagłówki prowadzą do plików C#. W kolumnie Java podano sygnatury z [pakietu values](../../java/rurilib-values/src/main/java/org/openbullet/rurilib/values). Kilka pozycji w komórce może oznaczać przeciążenia, wybór jednostki albo kolejne kroki jednej operacji. Mapę C# należy aktualizować ręcznie po zmianach źródeł.

### [BoolExtensions](../../RuriLib/Extensions/BoolExtensions.cs)

| Metoda C# | Java 27 | Testy |
|---|---|---|
| `AsBool(bool)` | Bez zmiany | — |
| `AsInt(bool)` | `ScalarConverter.toInt(boolean)` | ScalarConverterTest |
| `AsLong(bool)` | `ScalarConverter.toLong(boolean)` | ScalarConverterTest |
| `AsFloat(bool)` | `ScalarConverter.toFloat(boolean)` | ScalarConverterTest |
| `AsDouble(bool)` | `ScalarConverter.toDouble(boolean)` | ScalarConverterTest |
| `AsBytes(bool)` | `PrimitiveConverter.toByteArray(boolean)` | PrimitiveConverterTest |
| `AsString(bool)` | `ScalarConverter.format(boolean)` | ScalarConverterTest |
| `AsList(bool)` | `StringCollections.toList(boolean)` | StringCollectionsTest |
| `AsDict(bool)` | `StringCollections.toDictionary(boolean)` | StringCollectionsTest |

### [ByteArrayExtensions](../../RuriLib/Extensions/ByteArrayExtensions.cs)

| Metoda C# | Java 27 | Testy |
|---|---|---|
| `AsBool(byte[])` | `PrimitiveConverter.toBoolean(byte[])` | PrimitiveConverterTest |
| `AsInt(byte[])` | `PrimitiveConverter.toInt(byte[])` | PrimitiveConverterTest |
| `AsLong(byte[])` | `PrimitiveConverter.toLong(byte[])` | PrimitiveConverterTest |
| `AsFloat(byte[])` | `PrimitiveConverter.toFloat(byte[])` | PrimitiveConverterTest |
| `AsDouble(byte[])` | `PrimitiveConverter.toDouble(byte[])` | PrimitiveConverterTest |
| `AsBytes(byte[])` | Bez zmiany | — |
| `AsString(byte[])` | `Utf8Converter.fromByteArray(byte[])` | Utf8ConverterTest |
| `AsList(byte[])` | `StringCollections.toList(byte[])` | StringCollectionsTest |
| `AsDict(byte[])` | `StringCollections.toDictionary(byte[])` | StringCollectionsTest |

### [DictionaryOfStringsExtensions](../../RuriLib/Extensions/DictionaryOfStringsExtensions.cs)

| Metoda C# | Java 27 | Testy |
|---|---|---|
| `AsBool(Dictionary<string, string>)` | Niedozwolone | — |
| `AsInt(Dictionary<string, string>)` | Niedozwolone | — |
| `AsLong(Dictionary<string, string>)` | Niedozwolone | — |
| `AsFloat(Dictionary<string, string>)` | Niedozwolone | — |
| `AsDouble(Dictionary<string, string>)` | Niedozwolone | — |
| `AsBytes(Dictionary<string, string>)` | Niedozwolone | — |
| `AsString(Dictionary<string, string>)` | `StringCollections.format(Map)` | StringCollectionsTest |
| `AsList(Dictionary<string, string>)` | `StringCollections.toList(Map)` | StringCollectionsTest |
| `AsDict(Dictionary<string, string>)` | Bez zmiany | — |

### [DoubleExtensions](../../RuriLib/Extensions/DoubleExtensions.cs)

| Metoda C# | Java 27 | Testy |
|---|---|---|
| `AsBool(double)` | `ScalarConverter.toBoolean(double)` | ScalarConverterTest |
| `AsInt(double)` | `ScalarConverter.toInt(double)` | ScalarConverterTest |
| `AsLong(double)` | `ScalarConverter.toLong(double)` | ScalarConverterTest |
| `AsFloat(double)` | `ScalarConverter.toFloat(double)` | ScalarConverterTest |
| `AsDouble(double)` | `ScalarConverter.toDouble(double)` | ScalarConverterTest |
| `AsBytes(double)` | `PrimitiveConverter.toByteArray(double)` | PrimitiveConverterTest |
| `AsString(double)` | `ScalarConverter.format(double)` | ScalarConverterTest |
| `AsList(double)` | `StringCollections.toList(double)` | StringCollectionsTest |
| `AsDict(double)` | `StringCollections.toDictionary(double)` | StringCollectionsTest |
| `ToSingle(double)` | `ScalarConverter.toFloat(double)` | ScalarConverterTest |
| `ToInt(double)` | `ScalarConverter.toInt(double)` | ScalarConverterTest |
| `ToLong(double)` | `ScalarConverter.toLong(double)` | ScalarConverterTest |

### [EnumeratorExtensions](../../RuriLib/Extensions/EnumeratorExtensions.cs)

| Metoda C# | Java 27 | Testy |
|---|---|---|
| `ToEnumerable(IEnumerator<T>)` | `CollectionExtensions.toIterable(Iterator)` | CollectionExtensionsTest |

### [ExceptionExtensions](../../RuriLib/Extensions/ExceptionExtensions.cs)

| Metoda C# | Java 27 | Testy |
|---|---|---|
| `PrettyPrint(Exception)` | `ExceptionExtensions.prettyPrint(Throwable)` | ExceptionExtensionsTest |

### [FloatExtensions](../../RuriLib/Extensions/FloatExtensions.cs)

| Metoda C# | Java 27 | Testy |
|---|---|---|
| `AsBool(float)` | `ScalarConverter.toBoolean(double)` | ScalarConverterTest |
| `AsInt(float)` | `ScalarConverter.toInt(float)` | ScalarConverterTest |
| `AsLong(float)` | `ScalarConverter.toLong(double)` | ScalarConverterTest |
| `AsFloat(float)` | Bez zmiany | — |
| `AsDouble(float)` | `ScalarConverter.toDouble(double)` | ScalarConverterTest |
| `AsBytes(float)` | `PrimitiveConverter.toByteArray(float)` | PrimitiveConverterTest |
| `AsString(float)` | `ScalarConverter.format(float)` | ScalarConverterTest |
| `AsList(float)` | `StringCollections.toList(float)` | StringCollectionsTest |
| `AsDict(float)` | `StringCollections.toDictionary(float)` | StringCollectionsTest |

### [IEnumerableExtensions](../../RuriLib/Extensions/IEnumerableExtensions.cs)

| Metoda C# | Java 27 | Testy |
|---|---|---|
| `Clone(IEnumerable<T>)` | `CollectionExtensions.copyElements(Iterable, UnaryOperator)` | ClonerTest<br>CollectionExtensionsTest |

### [ListExtensions](../../RuriLib/Extensions/IListExtensions.cs)

| Metoda C# | Java 27 | Testy |
|---|---|---|
| `Shuffle(IList<T>, Random?)` | `CollectionExtensions.shuffle(List)`<br>`CollectionExtensions.shuffle(List, RandomGenerator)` | CollectionExtensionsTest |

### [IntExtensions](../../RuriLib/Extensions/IntExtensions.cs)

| Metoda C# | Java 27 | Testy |
|---|---|---|
| `AsBool(int)` | `ScalarConverter.toBoolean(long)` | ScalarConverterTest |
| `AsInt(int)` | Bez zmiany | — |
| `AsLong(int)` | `ScalarConverter.toLong(long)` | ScalarConverterTest |
| `AsFloat(int)` | `ScalarConverter.toFloat(long)` | ScalarConverterTest |
| `AsDouble(int)` | `ScalarConverter.toDouble(double)` | ScalarConverterTest |
| `AsBytes(int)` | `PrimitiveConverter.toByteArray(int)` | PrimitiveConverterTest |
| `AsString(int)` | `ScalarConverter.format(long)` | ScalarConverterTest |
| `AsList(int)` | `StringCollections.toList(long)` | StringCollectionsTest |
| `AsDict(int)` | `StringCollections.toDictionary(long)` | StringCollectionsTest |

### [ListOfStringsExtensions](../../RuriLib/Extensions/ListOfStringsExtensions.cs)

| Metoda C# | Java 27 | Testy |
|---|---|---|
| `AsBool(List<string>)` | `StringCollections.toBoolean(List)` | StringCollectionsTest |
| `AsInt(List<string>)` | `StringCollections.toInt(List)` | StringCollectionsTest |
| `AsLong(List<string>)` | `StringCollections.toLong(List)` | StringCollectionsTest |
| `AsFloat(List<string>)` | `StringCollections.toFloat(List)` | StringCollectionsTest |
| `AsDouble(List<string>)` | `StringCollections.toDouble(List)` | StringCollectionsTest |
| `AsBytes(List<string>)` | `StringCollections.toByteArray(List)` | StringCollectionsTest |
| `AsString(List<string>)` | `StringCollections.format(List)` | StringCollectionsTest |
| `AsList(List<string>)` | Bez zmiany | — |
| `AsDict(List<string>)` | `StringCollections.toDictionary(List)` | StringCollectionsTest |

### [LongExtensions](../../RuriLib/Extensions/LongExtensions.cs)

| Metoda C# | Java 27 | Testy |
|---|---|---|
| `AsBool(long)` | `ScalarConverter.toBoolean(long)` | ScalarConverterTest |
| `AsInt(long)` | `ScalarConverter.toInt(long)` | ScalarConverterTest |
| `AsLong(long)` | `ScalarConverter.toLong(long)` | ScalarConverterTest |
| `AsFloat(long)` | `ScalarConverter.toFloat(long)` | ScalarConverterTest |
| `AsDouble(long)` | `ScalarConverter.toDouble(double)` | ScalarConverterTest |
| `AsBytes(long)` | `PrimitiveConverter.toByteArray(long)` | PrimitiveConverterTest |
| `AsString(long)` | `ScalarConverter.format(long)` | ScalarConverterTest |
| `AsList(long)` | `StringCollections.toList(long)` | StringCollectionsTest |
| `AsDict(long)` | `StringCollections.toDictionary(long)` | StringCollectionsTest |

### [ObjectExtensions](../../RuriLib/Extensions/ObjectExtensions.cs)

| Metoda C# | Java 27 | Testy |
|---|---|---|
| `DynamicAsString(object)` | `DynamicConverter.format(Object)` | DynamicConverterTest |
| `DynamicAsInt(object)` | `DynamicConverter.toInt(Object)` | DynamicConverterTest |
| `DynamicAsLong(object)` | `DynamicConverter.toLong(Object)` | DynamicConverterTest |
| `DynamicAsFloat(object)` | `DynamicConverter.toFloat(Object)` | DynamicConverterTest |
| `DynamicAsDouble(object)` | `DynamicConverter.toDouble(Object)` | DynamicConverterTest |
| `DynamicAsBool(object)` | `DynamicConverter.toBoolean(Object)` | DynamicConverterTest |
| `DynamicAsList(object)` | `DynamicConverter.toList(Object)` | DynamicConverterTest |
| `DynamicAsDict(object)` | `DynamicConverter.toDictionary(Object)` | DynamicConverterTest |
| `DynamicAsBytes(object)` | `DynamicConverter.toByteArray(Object)` | DynamicConverterTest |

### [StringExtensions](../../RuriLib/Extensions/StringExtensions.cs)

| Metoda C# | Java 27 | Testy |
|---|---|---|
| `AsBool(string)` | `ScalarParser.parseBoolean(String)` | ScalarParserTest |
| `AsInt(string)` | `ScalarParser.parseInt(String)` | ScalarParserTest |
| `AsLong(string)` | `ScalarParser.parseLong(String)` | ScalarParserTest |
| `AsFloat(string)` | `ScalarParser.parseFloat(String)` | ScalarParserTest |
| `AsDouble(string)` | `ScalarParser.parseDouble(String)` | ScalarParserTest |
| `AsBytes(string)` | `Utf8Converter.toByteArray(String)` | Utf8ConverterTest |
| `AsString(string)` | Bez zmiany | — |
| `AsList(string)` | `StringCollections.toList(String)` | StringCollectionsTest |
| `AsDict(string)` | `StringCollections.toDictionary(String)` | StringCollectionsTest |
| `Unescape(string, bool)` | `StringExtensions.unescape(String)`<br>`StringExtensions.unescape(String, boolean)` | StringExtensionsTest |
| `PadLeftToNearestMultiple(string, int, char)` | `StringExtensions.padLeftToNearestMultiple(String, int)`<br>`StringExtensions.padLeftToNearestMultiple(String, int, char)` | StringExtensionsTest |
| `SplitInChunks(string, int, bool)` | `StringExtensions.splitInChunks(String, int)`<br>`StringExtensions.splitInChunks(String, int, boolean)` | StringExtensionsTest |
| `IsSubPathOf(string, string)` | `StringExtensions.isSubPathOf(String, String)` | FileUtilsTest |
| `WithEnding(string?, string)` | `StringExtensions.withEnding(String, String)` | StringExtensionsTest |
| `RightMostCharacters(string, int)` | `StringExtensions.rightMostCharacters(String, int)` | StringExtensionsTest |
| `ToReadableName(string)` | `StringExtensions.toReadableName(String)` | StringExtensionsTest |
| `ToValidFileName(string, bool)` | `StringExtensions.toValidFileName(String)`<br>`StringExtensions.toValidFileName(String, boolean)` | FileUtilsTest |
| `CountOccurrences(string, string)` | `StringExtensions.countOccurrences(String, String)` | StringExtensionsTest |
| `TruncatePretty(string, int)` | `StringExtensions.truncatePretty(String, int)` | StringExtensionsTest |
| `CountLines(string)` | `StringExtensions.countLines(String)` | StringExtensionsTest |

### [Base64Converter](../../RuriLib/Functions/Conversion/Base64Converter.cs)

| Metoda C# | Java 27 | Testy |
|---|---|---|
| `ToByteArray(string, bool)` | `Base64Converter.toByteArray(String)`<br>`Base64Converter.toByteArray(String, boolean)` | ByteConverterTest |
| `ToBase64String(byte[], bool)` | `Base64Converter.toBase64String(byte[])`<br>`Base64Converter.toBase64String(byte[], boolean)` | ByteConverterTest |

### [BinaryConverter](../../RuriLib/Functions/Conversion/BinaryConverter.cs)

| Metoda C# | Java 27 | Testy |
|---|---|---|
| `ToByteArray(string, bool)` | `BinaryConverter.toByteArray(String)`<br>`BinaryConverter.toByteArray(String, boolean)` | ByteConverterTest |
| `ToBinaryString(byte[])` | `BinaryConverter.toBinaryString(byte[])` | ByteConverterTest |

### [HexConverter](../../RuriLib/Functions/Conversion/HexConverter.cs)

| Metoda C# | Java 27 | Testy |
|---|---|---|
| `ToByteArray(string, bool)` | `HexConverter.toByteArray(String)`<br>`HexConverter.toByteArray(String, boolean)` | ByteConverterTest |
| `ToHexString(byte[])` | `HexConverter.toHexString(byte[])` | ByteConverterTest |

### [SizeConverter](../../RuriLib/Functions/Conversion/SizeConverter.cs)

| Metoda C# | Java 27 | Testy |
|---|---|---|
| `ToReadableSize(long, bool, bool, int)` | `SizeConverter.toReadableSize(long)`<br>`SizeConverter.toReadableSize(long, boolean, boolean, int)` | ConversionContractTest<br>SizeConverterTest |

### [FileLocker](../../RuriLib/Functions/Files/FileLocker.cs)

| Metoda C# | Java 27 | Testy |
|---|---|---|
| `GetHandle(string)` | `FileLocker.getHandle(Path)` | FileLockerTest |

### [RWLock](../../RuriLib/Functions/Files/FileLocker.cs)

| Metoda C# | Java 27 | Testy |
|---|---|---|
| `EnterReadLock(CancellationToken)` | `FileLocker.enterReadLock()` | FileLockerTest |
| `EnterWriteLock(CancellationToken)` | `FileLocker.enterWriteLock()` | FileLockerTest |
| `ExitReadLock()` | `KeyedLocker.Lease.close()` | FileLockerTest<br>KeyedLockerTest |
| `ExitWriteLock()` | `KeyedLocker.Lease.close()` | FileLockerTest<br>KeyedLockerTest |
| `Dispose()` | Automatycznie | — |

### [FileUtils](../../RuriLib/Functions/Files/FileUtils.cs)

| Metoda C# | Java 27 | Testy |
|---|---|---|
| `GetFirstAvailableFileName(string)` | `FileUtils.getFirstAvailableFileName(Path)` | FileUtilsTest |
| `ReplaceInvalidFileNameChars(string, string)` | `FileUtils.replaceInvalidFileNameChars(String)`<br>`FileUtils.replaceInvalidFileNameChars(String, String)` | FileUtilsTest |
| `ThrowIfNotInCWD(string)` | `FileUtils.throwIfNotInCwd(Path)` | FileUtilsTest |
| `CreatePath(string)` | `FileUtils.createPath(Path)` | FileUtilsTest |
| `CountLines(string)` | `FileUtils.countLines(Path)` | FileUtilsTest |

### [TimeConverter](../../RuriLib/Functions/Time/TimeConverter.cs)

| Metoda C# | Java 27 | Testy |
|---|---|---|
| `ToUnixTime(DateTime, bool)` | `TimeConverter.toSeconds(Instant)`<br>`TimeConverter.toMillis(Instant)` | ConversionContractTest<br>TimeConverterTest |
| `ToDateTimeUtc(long, bool)` | `TimeConverter.fromSeconds(long)`<br>`TimeConverter.fromMillis(long)` | ConversionContractTest<br>TimeConverterTest |
| `ToDateTime(string, string)` | `TimeConverter.parseUtc(String)`<br>`TimeConverter.parseUtc(String, String)` | ConversionContractTest<br>TimeConverterTest |
| `ToISO8601(DateTime)` | `TimeConverter.formatUtc(Instant)` | ConversionContractTest<br>TimeConverterTest |

### [AsyncLocker](../../RuriLib/Helpers/AsyncLocker.cs)

| Metoda C# | Java 27 | Testy |
|---|---|---|
| `Acquire(string, CancellationToken)` | `KeyedLocker.acquire(Object)` | KeyedLockerTest |
| `Acquire(Type, string, CancellationToken)` | `KeyedLocker.methodKey(Class, String)`<br>`KeyedLocker.acquire(Object)` | KeyedLockerTest |
| `Release(string)` | `KeyedLocker.Lease.close()` | FileLockerTest<br>KeyedLockerTest |
| `Release(Type, string)` | `KeyedLocker.Lease.close()` | FileLockerTest<br>KeyedLockerTest |
| `Dispose()` | Automatycznie | — |

### [Cloner](../../RuriLib/Helpers/Cloner.cs)

| Metoda C# | Java 27 | Testy |
|---|---|---|
| `Clone(T)` | `Cloner.clone(Object)` | ClonerTest |

### [GZip](../../RuriLib/Helpers/GZip.cs)

| Metoda C# | Java 27 | Testy |
|---|---|---|
| `Zip(byte[])` | `GZip.zip(byte[])` | GZipTest |
| `Unzip(byte[])` | `GZip.unzip(byte[], int)` | GZipTest |

### [CommandLineArgumentParser](../../RuriLib/Helpers/CommandLineArgumentParser.cs)

| Metoda C# | Java 27 | Testy |
|---|---|---|
| `Parse(string?)` | `CommandLineArgumentParser.parse(String)` | CommandLineArgumentParserTest |
| `ParseMany(params string?[])` | `CommandLineArgumentParser.parseMany(String[])` | CommandLineArgumentParserTest |

### [OpenBullet2.Core.Extensions.TimespanExtensions](../../OpenBullet2.Core/Extensions/TimespanExtensions.cs)

| Metoda C# | Java 27 | Testy |
|---|---|---|
| `ToReadableAgeString(TimeSpan)` | `DurationExtensions.toReadableAgeString(Duration)` | DurationExtensionsTest |
| `ToReadableString(TimeSpan)` | `DurationExtensions.toReadableString(Duration)` | DurationExtensionsTest |

### [OpenBullet2.Core.Extensions.StringExtensions](../../OpenBullet2.Core/Extensions/StringExtensions.cs)

| Metoda C# | Java 27 | Testy |
|---|---|---|
| `BeautifyName(string)` | `StringExtensions.beautifyName(String)` | StringExtensionsTest |
