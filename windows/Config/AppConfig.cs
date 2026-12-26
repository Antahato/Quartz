using System.Security.Cryptography;
using System.Text.Json;

namespace Quartz.Windows.Config;

public sealed class AppConfig
{
    public const string DefaultGitHubRepo = "Antahato/Quartz";

    public string Pin { get; set; } = GeneratePin();
    public bool RequirePin { get; set; } = true;
    public int DiscoveryPort { get; set; } = 45678;
    public int TcpPort { get; set; } = 45679;
    public int UdpPort { get; set; } = 45680;
    public float MouseSensitivity { get; set; } = 1.0f;
    public bool MinimizeToTray { get; set; } = true;
    public string GitHubRepo { get; set; } = DefaultGitHubRepo;
    public bool AutoCheckUpdates { get; set; } = true;

    private static readonly JsonSerializerOptions JsonOptions = new()
    {
        WriteIndented = true
    };

    public static string ConfigPath => Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData),
        "Quartz",
        "config.json");

    public static string GeneratePin()
    {
        int value = RandomNumberGenerator.GetInt32(0, 10000);
        return value.ToString("D4");
    }

    public static AppConfig Load()
    {
        try
        {
            if (File.Exists(ConfigPath))
            {
                string json = File.ReadAllText(ConfigPath);
                var loaded = JsonSerializer.Deserialize<AppConfig>(json);
                if (loaded is not null)
                {
                    if (string.IsNullOrWhiteSpace(loaded.Pin) || loaded.Pin.Length != 4)
                    {
                        loaded.Pin = GeneratePin();
                    }
                    if (string.IsNullOrWhiteSpace(loaded.GitHubRepo))
                    {
                        loaded.GitHubRepo = DefaultGitHubRepo;
                        loaded.Save();
                    }
                    return loaded;
                }
            }
        }
        catch
        {
            // Fall back to defaults
        }

        var fresh = new AppConfig();
        fresh.Save();
        return fresh;
    }

    public void Save()
    {
        try
        {
            string? dir = Path.GetDirectoryName(ConfigPath);
            if (!string.IsNullOrEmpty(dir))
            {
                Directory.CreateDirectory(dir);
            }
            File.WriteAllText(ConfigPath, JsonSerializer.Serialize(this, JsonOptions));
        }
        catch
        {
        }
    }
}
