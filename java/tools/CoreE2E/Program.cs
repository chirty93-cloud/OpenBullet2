using Microsoft.Extensions.Options;
using OpenBullet2.Core.Models.Settings;
using OpenBullet2.Core.Options;
using OpenBullet2.Core.Services;

if (args.Length != 1 || args[0] is not ("create" or "changed" or "restored"))
    throw new ArgumentException("Expected create, changed or restored");

var paths = new UserDataDirectoryProvider(Options.Create(
    new UserDataSettingsOptions { UserDataFolder = "Dane Łódź" }));
var file = paths.GetPath("OpenBulletSettings.json");
if (File.Exists(file) == (args[0] == "create"))
    throw new InvalidOperationException("Unexpected profile state");

var service = new OpenBulletSettingsService(paths.RootPath);
if (args[0] == "create")
{
    service.Settings.CustomizationSettings.Theme = "Łąka";
    service.Settings.CustomizationSettings.WordWrap = true;
    service.Settings.CustomizationSettings.BackgroundImagePath = "private-marker";
    await service.SaveAsync();
}

var saved = new OpenBulletSettingsService(paths.RootPath).Settings;
bool changed = args[0] == "changed";
if (saved.GeneralSettings.Culture != (changed ? "pl" : "en")
    || saved.GeneralSettings.UpdateChannel != (changed ? UpdateChannel.Staging : UpdateChannel.Release)
    || saved.CustomizationSettings.Theme != "Łąka" || !saved.CustomizationSettings.WordWrap
    || saved.CustomizationSettings.BackgroundImagePath != "private-marker")
    throw new InvalidDataException("Profile round trip failed");
Console.WriteLine("core:" + args[0]);
