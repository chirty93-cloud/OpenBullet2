using System;
using System.IO;
using System.Linq;
using Microsoft.Data.Sqlite;
using Microsoft.EntityFrameworkCore;
using OpenBullet2.Core;

if (args.Length != 1) throw new ArgumentException("Expected a new fixture directory");
var directory = Directory.CreateDirectory(args[0]);
ApplicationDbContext OpenDatabase(string name, bool create = true)
{
    var path = Path.Combine(directory.FullName, name);
    if (create) File.Open(path, FileMode.CreateNew, FileAccess.Write).Dispose();
    var connection = new SqliteConnectionStringBuilder { DataSource = path, Pooling = false, Mode = SqliteOpenMode.ReadWrite };
    var options = new DbContextOptionsBuilder<ApplicationDbContext>().UseSqlite(connection.ToString());
    return new ApplicationDbContext(options.Options);
}

string[] migrations;
using (var reference = OpenDatabase("reference.db"))
{
    reference.Database.Migrate();
    migrations = reference.Database.GetAppliedMigrations().ToArray();
}

using (var source = OpenDatabase("source.db"))
    source.Database.Migrate();

// Preserve each intermediate state, then resume on a separate copy with a new connection.
for (int i = 0; i < migrations.Length - 1; i++)
{
    var name = $"stage-{i + 1}.db";
    using (var stage = OpenDatabase(name))
    {
        stage.Database.Migrate(migrations[i]);
        if (!stage.Database.GetAppliedMigrations().SequenceEqual(migrations.Take(i + 1)))
            throw new InvalidOperationException("Unexpected intermediate migration history");
    }
    var resumed = $"resumed-{i + 1}.db";
    File.Copy(Path.Combine(directory.FullName, name), Path.Combine(directory.FullName, resumed));
    using var upgrade = OpenDatabase(resumed, create: false);
    upgrade.Database.Migrate();
}

// The migration attributes refer to this type. No application services or seed data are needed.
namespace OpenBullet2.Core
{
    internal sealed class ApplicationDbContext(DbContextOptions<ApplicationDbContext> options)
        : DbContext(options);
}
