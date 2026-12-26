using System.Diagnostics;
using System.IO.Compression;
using System.Net;
using System.Net.Http.Headers;
using System.Text.Json;

namespace Quartz.Windows.Updater;

public sealed record UpdateInfo(
    string CurrentVersion,
    string LatestVersion,
    string ReleaseNotes,
    string AssetName,
    string DownloadUrl,
    long AssetSizeBytes,
    string HtmlUrl
);

public sealed record UpdateCheckResult(
    bool Success,
    bool UpdateAvailable,
    UpdateInfo? Update,
    string Message
);

public readonly record struct DownloadProgress(long BytesReceived, long? TotalBytes)
{
    public int Percent => TotalBytes is > 0
        ? (int)Math.Clamp(BytesReceived * 100L / TotalBytes.Value, 0, 100)
        : 0;
}

public sealed class GitHubUpdateService
{
    public const string CurrentVersion = "0.2.0";

    private static readonly HttpClient Http = CreateHttpClient();

    private static HttpClient CreateHttpClient()
    {
        var client = new HttpClient { Timeout = TimeSpan.FromSeconds(25) };
        client.DefaultRequestHeaders.UserAgent.Add(new ProductInfoHeaderValue("Quartz-Windows", CurrentVersion));
        client.DefaultRequestHeaders.Accept.Add(new MediaTypeWithQualityHeaderValue("application/vnd.github+json"));
        return client;
    }

    public static bool IsValidRepo(string? repo)
    {
        if (string.IsNullOrWhiteSpace(repo)) return false;
        string trimmed = repo.Trim();
        int slash = trimmed.IndexOf('/');
        if (slash <= 0 || slash != trimmed.LastIndexOf('/') || slash >= trimmed.Length - 1)
        {
            return false;
        }
        return !trimmed.Any(char.IsWhiteSpace);
    }

    public static bool IsNewerVersion(string remoteTag, string localVersion)
    {
        if (!TryParseSemVer(remoteTag, out var r) || !TryParseSemVer(localVersion, out var l))
        {
            return false;
        }
        if (r.Major != l.Major) return r.Major > l.Major;
        if (r.Minor != l.Minor) return r.Minor > l.Minor;
        if (r.Patch != l.Patch) return r.Patch > l.Patch;
        // Stable release > prerelease of same version
        if (l.IsPreRelease && !r.IsPreRelease) return true;
        return false;
    }

    private static bool TryParseSemVer(string raw, out (int Major, int Minor, int Patch, bool IsPreRelease) ver)
    {
        ver = default;
        if (string.IsNullOrWhiteSpace(raw)) return false;

        string s = raw.Trim();
        if (s.StartsWith('v') || s.StartsWith('V')) s = s[1..];

        bool pre = false;
        int dash = s.IndexOf('-');
        if (dash >= 0)
        {
            pre = true;
            s = s[..dash];
        }
        int plus = s.IndexOf('+');
        if (plus >= 0) s = s[..plus];

        string[] parts = s.Split('.');
        if (parts.Length < 2 || parts.Length > 3) return false;
        if (!int.TryParse(parts[0], out int maj) || !int.TryParse(parts[1], out int min)) return false;
        int pat = 0;
        if (parts.Length == 3 && !int.TryParse(parts[2], out pat)) return false;

        ver = (maj, min, pat, pre);
        return true;
    }

    public static UpdateCheckResult ParseReleaseJson(string json, string currentVersion)
    {
        using var doc = JsonDocument.Parse(json);
        var root = doc.RootElement;

        string tag = root.TryGetProperty("tag_name", out var tagEl) ? (tagEl.GetString() ?? "") : "";
        string body = root.TryGetProperty("body", out var bodyEl) ? (bodyEl.GetString() ?? "") : "";
        string htmlUrl = root.TryGetProperty("html_url", out var htmlEl) ? (htmlEl.GetString() ?? "") : "";

        if (string.IsNullOrWhiteSpace(tag))
        {
            return new UpdateCheckResult(false, false, null, "В релизе GitHub отсутствует tag_name.");
        }

        if (!IsNewerVersion(tag, currentVersion))
        {
            return new UpdateCheckResult(true, false, null, $"Установлена актуальная версия (v{currentVersion}).");
        }

        string? bestName = null;
        string? bestUrl = null;
        long bestSize = 0;
        int bestPriority = -1;

        if (root.TryGetProperty("assets", out var assetsEl) && assetsEl.ValueKind == JsonValueKind.Array)
        {
            foreach (var asset in assetsEl.EnumerateArray())
            {
                string name = asset.TryGetProperty("name", out var nEl) ? (nEl.GetString() ?? "") : "";
                string url = asset.TryGetProperty("browser_download_url", out var uEl) ? (uEl.GetString() ?? "") : "";
                long size = asset.TryGetProperty("size", out var sEl) && sEl.TryGetInt64(out long sz) ? sz : 0;

                if (string.IsNullOrWhiteSpace(name) || !url.StartsWith("https://", StringComparison.OrdinalIgnoreCase))
                {
                    continue;
                }

                string lower = name.ToLowerInvariant();
                int priority = -1;
                if (lower.EndsWith(".zip") && (lower.Contains("win") || lower.Contains("windows"))) priority = 4;
                else if (lower.EndsWith(".zip")) priority = 3;
                else if (lower.EndsWith(".exe") && (lower.Contains("quartz") || lower.Contains("win"))) priority = 2;
                else if (lower.EndsWith(".exe")) priority = 1;

                if (priority > bestPriority)
                {
                    bestPriority = priority;
                    bestName = name;
                    bestUrl = url;
                    bestSize = size;
                }
            }
        }

        if (bestUrl is null || bestName is null)
        {
            return new UpdateCheckResult(false, true, null, $"Найдена версия {tag}, но в релизе нет HTTPS-файла (.zip/.exe) для Windows.");
        }

        string cleanVer = tag.TrimStart('v', 'V');
        var info = new UpdateInfo(currentVersion, cleanVer, body.Trim(), bestName, bestUrl, bestSize, htmlUrl);
        return new UpdateCheckResult(true, true, info, $"Доступно обновление v{cleanVer}!");
    }

    public async Task<UpdateCheckResult> CheckForUpdateAsync(string repo, CancellationToken ct = default)
    {
        if (!IsValidRepo(repo))
        {
            return new UpdateCheckResult(false, false, null, "Укажите GitHub-репозиторий в формате owner/repo.");
        }

        string url = $"https://api.github.com/repos/{repo.Trim()}/releases/latest";
        try
        {
            using var resp = await Http.GetAsync(url, ct);
            if (resp.StatusCode == HttpStatusCode.NotFound)
            {
                return new UpdateCheckResult(false, false, null, "Репозиторий или релиз не найден (404).");
            }
            if (resp.StatusCode == HttpStatusCode.Forbidden)
            {
                return new UpdateCheckResult(false, false, null, "Превышен лимит GitHub API (403). Попробуйте позже.");
            }
            resp.EnsureSuccessStatusCode();
            string json = await resp.Content.ReadAsStringAsync(ct);
            return ParseReleaseJson(json, CurrentVersion);
        }
        catch (Exception ex)
        {
            return new UpdateCheckResult(false, false, null, $"Ошибка проверки: {ex.Message}");
        }
    }

    public async Task<string> DownloadAssetAsync(
        UpdateInfo info,
        IProgress<DownloadProgress>? progress = null,
        CancellationToken ct = default)
    {
        if (!info.DownloadUrl.StartsWith("https://", StringComparison.OrdinalIgnoreCase))
        {
            throw new InvalidOperationException("Разрешены только HTTPS-ссылки для загрузки обновлений.");
        }

        string updatesDir = Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
            "Quartz",
            "updates");
        Directory.CreateDirectory(updatesDir);

        string safeName = Path.GetFileName(info.AssetName);
        string destPath = Path.Combine(updatesDir, safeName);

        using var resp = await Http.GetAsync(info.DownloadUrl, HttpCompletionOption.ResponseHeadersRead, ct);
        resp.EnsureSuccessStatusCode();

        long? total = resp.Content.Headers.ContentLength ?? (info.AssetSizeBytes > 0 ? info.AssetSizeBytes : null);
        await using var netStream = await resp.Content.ReadAsStreamAsync(ct);
        await using var fileStream = new FileStream(destPath, FileMode.Create, FileAccess.Write, FileShare.None, 81920, useAsync: true);

        byte[] buffer = new byte[81920];
        long received = 0;
        int read;
        while ((read = await netStream.ReadAsync(buffer, ct)) > 0)
        {
            await fileStream.WriteAsync(buffer.AsMemory(0, read), ct);
            received += read;
            progress?.Report(new DownloadProgress(received, total));
        }

        return destPath;
    }

    public static (bool Ok, string Message) ApplyUpdateAndRestart(string downloadedFilePath)
    {
        string appDir = AppContext.BaseDirectory.TrimEnd(Path.DirectorySeparatorChar);
        string currentExe = Environment.ProcessPath ?? Path.Combine(appDir, "Quartz.exe");
        int pid = Environment.ProcessId;

        // Verify write permissions to app directory (no UAC bypass)
        try
        {
            string probe = Path.Combine(appDir, $".quartz_write_test_{pid}.tmp");
            File.WriteAllText(probe, "ok");
            File.Delete(probe);
        }
        catch
        {
            return (false, $"Нет прав на запись в папку {appDir}. Установите обновление вручную из файла:\n{downloadedFilePath}");
        }

        string updatesDir = Path.GetDirectoryName(downloadedFilePath)!;
        string lower = Path.GetFileName(downloadedFilePath).ToLowerInvariant();

        if (lower.EndsWith(".exe") && (lower.Contains("setup") || lower.Contains("installer")))
        {
            Process.Start(new ProcessStartInfo(downloadedFilePath) { UseShellExecute = true });
            return (true, "Запущен установщик обновления.");
        }

        string scriptPath = Path.Combine(updatesDir, "apply_update.cmd");

        if (lower.EndsWith(".zip"))
        {
            string staging = Path.Combine(updatesDir, "staging");
            if (Directory.Exists(staging)) Directory.Delete(staging, true);
            ZipFile.ExtractToDirectory(downloadedFilePath, staging);

            string script = $"""
@echo off
setlocal
:waitloop
tasklist /FI "PID eq {pid}" 2>NUL | find /I "{pid}" >NUL
if "%ERRORLEVEL%"=="0" (
    timeout /t 1 /nobreak >NUL
    goto waitloop
)
robocopy "{staging}" "{appDir}" /E /IS /IT /R:5 /W:1 >NUL
start "" "{currentExe}"
rmdir /s /q "{staging}" 2>NUL
del "%~f0" 2>NUL
""";
            File.WriteAllText(scriptPath, script);
        }
        else if (lower.EndsWith(".exe"))
        {
            string script = $"""
@echo off
setlocal
:waitloop
tasklist /FI "PID eq {pid}" 2>NUL | find /I "{pid}" >NUL
if "%ERRORLEVEL%"=="0" (
    timeout /t 1 /nobreak >NUL
    goto waitloop
)
copy /Y "{downloadedFilePath}" "{currentExe}" >NUL
start "" "{currentExe}"
del "%~f0" 2>NUL
""";
            File.WriteAllText(scriptPath, script);
        }
        else
        {
            return (false, $"Неподдерживаемый формат файла обновления: {downloadedFilePath}");
        }

        Process.Start(new ProcessStartInfo("cmd.exe", $"/c \"{scriptPath}\"")
        {
            UseShellExecute = false,
            CreateNoWindow = true
        });

        return (true, "Обновление применяется, Quartz перезапустится...");
    }
}
