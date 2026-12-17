using System;
using System.IO;
using Microsoft.Data.Sqlite;
using Microsoft.EntityFrameworkCore;
using OpenBullet2.Core;

if (args.Length != 1) throw new ArgumentException("Expected a new fixture directory");
var directory = Directory.CreateDirectory(args[0]);
foreach (var name in new[] { "reference.db", "source.db" })
{
    var path = Path.Combine(directory.FullName, name);
    using (File.Open(path, FileMode.CreateNew, FileAccess.Write)) { }
    var connection = new SqliteConnectionStringBuilder { DataSource = path, Pooling = false };
    var options = new DbContextOptionsBuilder<ApplicationDbContext>().UseSqlite(connection.ToString());
    using var context = new ApplicationDbContext(options.Options);
    context.Database.Migrate();
}

// The migration attributes refer to this type. No application services or seed data are needed.
namespace OpenBullet2.Core
{
    internal sealed class ApplicationDbContext(DbContextOptions<ApplicationDbContext> options)
        : DbContext(options);
}
