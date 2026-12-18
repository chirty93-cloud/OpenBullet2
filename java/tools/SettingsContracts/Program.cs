using System.Text.Json;
using System.Text.Json.Nodes;
using System.Text.Json.Serialization;
using Mapster;
using OpenBullet2.Core.Models.Settings;
using OpenBullet2.Web.Dtos.Settings;

if (args.Length != 1 || args[0] is not ("--check" or "--write"))
    throw new ArgumentException("Expected --check or --write from repository root");

const string fixture = "java/openbullet-settings/src/test/resources/safe-settings.tsv";
// Only the settings projections from WebMapperConfig and MVC's JSON options.
var mapping = new TypeAdapterConfig();
mapping.NewConfig<OpenBulletSettings, SafeOpenBulletSettingsDto>();
mapping.NewConfig<GeneralSettings, SafeOBGeneralSettingsDto>();
mapping.NewConfig<CustomizationSettings, SafeOBCustomizationSettingsDto>();
mapping.NewConfig<CustomizationSettings, OBCustomizationSettingsDto>();
var web = new JsonSerializerOptions(JsonSerializerDefaults.Web);
web.Converters.Add(new JsonStringEnumConverter(JsonNamingPolicy.CamelCase));

static IEnumerable<string> Inputs()
{
    foreach (var section in Enum.GetValues<ConfigSection>())
    foreach (var mode in Enum.GetValues<JobDisplayMode>())
        yield return JsonSerializer.Serialize(new
        {
            GeneralSettings = new
            {
                ConfigSectionOnLoad = section, DefaultJobDisplayMode = mode,
                JobManagerUpdateInterval = 750 + (int)section
            },
            CustomizationSettings = new
            {
                WordWrap = (int)section % 2 == 1, PlaySoundOnHit = mode == JobDisplayMode.Detailed
            }
        });

    yield return """{"GeneralSettings":{}}""";
    yield return """{"GeneralSettings":{"Culture":"pl","JobManagerUpdateInterval":2147483647,"Unknown":"local-only"},"CustomizationSettings":{"Theme":"Łódź 雪","MonacoTheme":"hc-black","WordWrap":true,"BackgroundImagePath":"local-only"},"SecuritySettings":{"AdminApiKey":"local-only"},"RemoteSettings":{"ConfigsEndpoints":[{"ApiKey":"local-only"}]}}""";
}

var cases = Inputs().Select(input =>
{
    var model = JsonSerializer.Deserialize<OpenBulletSettings>(input)!;
    var limited = model.Adapt<SafeOpenBulletSettingsDto>(mapping);
    var appearance = model.CustomizationSettings.Adapt<OBCustomizationSettingsDto>(mapping);
    return new[] { input, JsonSerializer.Serialize(limited, web), JsonSerializer.Serialize(appearance, web) };
}).ToArray();

if (args[0] == "--write")
{
    File.WriteAllLines(fixture, cases.Select(row => string.Join('\t', row)));
    return;
}

var rows = File.ReadAllLines(fixture);
if (rows.Length != cases.Length) throw new InvalidDataException("Settings case count changed");
for (var i = 0; i < rows.Length; i++)
{
    var columns = rows[i].Split('\t');
    if (columns.Length != 3) throw new InvalidDataException($"Invalid row {i + 1}");
    for (var j = 0; j < columns.Length; j++)
        if (!JsonNode.DeepEquals(JsonNode.Parse(columns[j]), JsonNode.Parse(cases[i][j])))
            throw new InvalidDataException($"Settings mismatch at row {i + 1}, column {j + 1}");
}
Console.WriteLine($"C# verified {cases.Length} pairs of settings views.");
