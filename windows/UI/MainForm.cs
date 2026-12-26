using System.Drawing;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using Quartz.Windows.Config;
using Quartz.Windows.Input;
using Quartz.Windows.Network;
using Quartz.Windows.Updater;

namespace Quartz.Windows.UI;

public sealed class MainForm : Form
{
    private static readonly Color BgDark = Color.FromArgb(15, 17, 26);
    private static readonly Color CardDark = Color.FromArgb(24, 28, 40);
    private static readonly Color AccentViolet = Color.FromArgb(167, 139, 250);
    private static readonly Color AccentIce = Color.FromArgb(96, 165, 250);
    private static readonly Color StatusGreen = Color.FromArgb(34, 197, 94);
    private static readonly Color StatusRed = Color.FromArgb(239, 68, 68);
    private static readonly Color TextPrimary = Color.FromArgb(241, 245, 249);
    private static readonly Color TextMuted = Color.FromArgb(148, 163, 184);

    private readonly AppConfig _config;
    private readonly Win32Input _input;
    private readonly DiscoveryServer _discovery;
    private readonly RemoteServer _server;
    private readonly GitHubUpdateService _updater = new();

    private readonly Label _lblStatusBadge;
    private readonly Button _btnToggleServer;
    private readonly Label _lblIps;
    private readonly Label _lblPin;
    private readonly CheckBox _chkRequirePin;
    private readonly Label _lblDevice;
    private readonly Label _lblPps;
    private readonly Button _btnDisconnect;
    private readonly TextBox _txtRepo;
    private readonly CheckBox _chkAutoUpdate;
    private readonly Button _btnCheckUpdate;
    private readonly Label _lblUpdateStatus;
    private readonly ProgressBar _prgUpdate;
    private readonly ListBox _lstLog;
    private readonly NotifyIcon _trayIcon;
    private readonly Icon _appIcon;

    private bool _exiting;

    public MainForm()
    {
        _config = AppConfig.Load();
        _input = new Win32Input { Sensitivity = _config.MouseSensitivity };
        _discovery = new DiscoveryServer(_config, AppendLog);
        _server = new RemoteServer(_config, _input);

        _appIcon = LoadAppIcon();
        Icon = _appIcon;
        Text = $"Quartz v{GitHubUpdateService.CurrentVersion} — PC Remote Host";
        Size = new Size(470, 720);
        MinimumSize = new Size(450, 660);
        StartPosition = FormStartPosition.CenterScreen;
        BackColor = BgDark;
        ForeColor = TextPrimary;
        Font = new Font("Segoe UI", 9.5f);

        var root = new TableLayoutPanel
        {
            Dock = DockStyle.Fill,
            Padding = new Padding(16),
            ColumnCount = 1,
            RowCount = 6,
            BackColor = BgDark
        };
        root.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        root.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        root.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        root.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        root.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        root.RowStyles.Add(new RowStyle(SizeType.Percent, 100));
        Controls.Add(root);

        // 1. Header
        var header = new Panel { Dock = DockStyle.Top, Height = 46, Margin = new Padding(0, 0, 0, 10) };
        var lblTitle = new Label
        {
            Text = $"◆ Quartz",
            Font = new Font("Segoe UI", 15.5f, FontStyle.Bold),
            ForeColor = TextPrimary,
            AutoSize = true,
            Location = new Point(0, 4)
        };
        _lblStatusBadge = new Label
        {
            Text = "● RUNNING",
            Font = new Font("Segoe UI", 9f, FontStyle.Bold),
            ForeColor = StatusGreen,
            AutoSize = true,
            Location = new Point(132, 11)
        };
        _btnToggleServer = CreateAccentButton("Stop", 84, 32);
        _btnToggleServer.Anchor = AnchorStyles.Top | AnchorStyles.Right;
        _btnToggleServer.Location = new Point(header.Width - 84, 6);
        _btnToggleServer.Click += (_, _) => ToggleServer();
        header.Controls.AddRange(new Control[] { lblTitle, _lblStatusBadge, _btnToggleServer });
        root.Controls.Add(header, 0, 0);

        // 2. Network & PIN Card
        var netCard = CreateCard(158);
        var lblNetTitle = CreateSectionTitle("NETWORK & PAIRING");
        lblNetTitle.Location = new Point(14, 12);

        var primaryIp = GetPrimaryLanIp();
        _lblIps = new Label
        {
            Text = GetLocalAddressesText(),
            Font = new Font("Consolas", 10.5f, FontStyle.Bold),
            ForeColor = TextPrimary,
            Location = new Point(14, 34),
            Size = new Size(300, 38)
        };

        var btnCopyIp = CreateSecondaryButton("Copy IP", 76, 28);
        btnCopyIp.Anchor = AnchorStyles.Top | AnchorStyles.Right;
        btnCopyIp.Location = new Point(netCard.Width - 90, 34);
        btnCopyIp.Click += (_, _) =>
        {
            string ip = GetPrimaryLanIp();
            if (!string.IsNullOrEmpty(ip))
            {
                Clipboard.SetText(ip);
                AppendLog($"Copied LAN IP: {ip}");
            }
        };

        var lblPorts = new Label
        {
            Text = $"Ports: TCP {_config.TcpPort}  •  UDP {_config.UdpPort}  •  Discovery {_config.DiscoveryPort}",
            Font = new Font("Segoe UI", 8.5f),
            ForeColor = TextMuted,
            Location = new Point(14, 74),
            AutoSize = true
        };

        var lblPinTitle = new Label
        {
            Text = "PIN:",
            Font = new Font("Segoe UI", 10f, FontStyle.Bold),
            ForeColor = TextMuted,
            Location = new Point(14, 110),
            AutoSize = true
        };

        _lblPin = new Label
        {
            Text = _config.Pin,
            Font = new Font("Consolas", 18f, FontStyle.Bold),
            ForeColor = AccentViolet,
            Location = new Point(56, 102),
            AutoSize = true
        };

        var btnNewPin = CreateSecondaryButton("New PIN", 84, 30);
        btnNewPin.Location = new Point(148, 104);
        btnNewPin.Click += (_, _) =>
        {
            _config.Pin = AppConfig.GeneratePin();
            _config.Save();
            _lblPin.Text = _config.Pin;
            AppendLog($"PIN rotated to {_config.Pin}");
        };

        _chkRequirePin = new CheckBox
        {
            Text = "Require PIN",
            Checked = _config.RequirePin,
            ForeColor = TextPrimary,
            AutoSize = true,
            Location = new Point(246, 109)
        };
        _chkRequirePin.CheckedChanged += (_, _) =>
        {
            _config.RequirePin = _chkRequirePin.Checked;
            _config.Save();
        };

        netCard.Controls.AddRange(new Control[] { lblNetTitle, _lblIps, btnCopyIp, lblPorts, lblPinTitle, _lblPin, btnNewPin, _chkRequirePin });
        root.Controls.Add(netCard, 0, 1);

        // 3. Connected Phone Card
        var devCard = CreateCard(90);
        var lblDevTitle = CreateSectionTitle("CONNECTED PHONE");
        lblDevTitle.Location = new Point(14, 10);

        _lblDevice = new Label
        {
            Text = "Waiting for Quartz Android...",
            Font = new Font("Segoe UI", 10.5f, FontStyle.Bold),
            ForeColor = TextMuted,
            Location = new Point(14, 32),
            AutoSize = true
        };

        _lblPps = new Label
        {
            Text = "0 pkt/s",
            Font = new Font("Consolas", 9f),
            ForeColor = TextMuted,
            Location = new Point(14, 58),
            AutoSize = true
        };

        _btnDisconnect = CreateSecondaryButton("Disconnect", 96, 30);
        _btnDisconnect.Anchor = AnchorStyles.Top | AnchorStyles.Right;
        _btnDisconnect.Location = new Point(devCard.Width - 110, 34);
        _btnDisconnect.Enabled = false;
        _btnDisconnect.Click += (_, _) => _server.DisconnectCurrentClient("Disconnected by host");

        devCard.Controls.AddRange(new Control[] { lblDevTitle, _lblDevice, _lblPps, _btnDisconnect });
        root.Controls.Add(devCard, 0, 2);

        // 4. Updates (GitHub Releases) Card
        var updCard = CreateCard(124);
        var lblUpdTitle = CreateSectionTitle($"UPDATES • GITHUB RELEASES (v{GitHubUpdateService.CurrentVersion})");
        lblUpdTitle.Location = new Point(14, 10);

        _txtRepo = new TextBox
        {
            Text = _config.GitHubRepo,
            PlaceholderText = "owner/Quartz",
            BackColor = BgDark,
            ForeColor = TextPrimary,
            BorderStyle = BorderStyle.FixedSingle,
            Font = new Font("Consolas", 9.5f),
            Location = new Point(14, 34),
            Size = new Size(210, 26)
        };
        _txtRepo.TextChanged += (_, _) =>
        {
            _config.GitHubRepo = _txtRepo.Text.Trim();
            _config.Save();
        };

        _btnCheckUpdate = CreateAccentButton("Check", 84, 28);
        _btnCheckUpdate.Location = new Point(234, 33);
        _btnCheckUpdate.Click += async (_, _) => await CheckUpdatesInteractiveAsync(silentIfUpToDate: false);

        _chkAutoUpdate = new CheckBox
        {
            Text = "Auto",
            Checked = _config.AutoCheckUpdates,
            ForeColor = TextMuted,
            AutoSize = true,
            Location = new Point(328, 37)
        };
        _chkAutoUpdate.CheckedChanged += (_, _) =>
        {
            _config.AutoCheckUpdates = _chkAutoUpdate.Checked;
            _config.Save();
        };

        _lblUpdateStatus = new Label
        {
            Text = string.IsNullOrWhiteSpace(_config.GitHubRepo)
                ? "Укажите GitHub-репозиторий (owner/repo) для автообновлений"
                : "Готово к проверке обновлений",
            Font = new Font("Segoe UI", 8.5f),
            ForeColor = TextMuted,
            Location = new Point(14, 70),
            Size = new Size(390, 20)
        };

        _prgUpdate = new ProgressBar
        {
            Location = new Point(14, 94),
            Size = new Size(390, 14),
            Visible = false
        };

        updCard.Controls.AddRange(new Control[] { lblUpdTitle, _txtRepo, _btnCheckUpdate, _chkAutoUpdate, _lblUpdateStatus, _prgUpdate });
        root.Controls.Add(updCard, 0, 3);

        // 5. Modules Strip
        var modCard = CreateCard(44);
        var lblModules = new Label
        {
            Text = "Modules:  [✓] Cursor   [✓] Keyboard & Media   [·] Gamepad (Phase 3)",
            Font = new Font("Segoe UI", 8.5f),
            ForeColor = TextMuted,
            Location = new Point(14, 13),
            AutoSize = true
        };
        modCard.Controls.Add(lblModules);
        root.Controls.Add(modCard, 0, 4);

        // 6. Activity Log
        var logPanel = new Panel { Dock = DockStyle.Fill, BackColor = CardDark, Padding = new Padding(10), Margin = new Padding(0, 4, 0, 0) };
        var lblLogTitle = CreateSectionTitle("ACTIVITY LOG");
        lblLogTitle.Dock = DockStyle.Top;
        lblLogTitle.Height = 20;

        _lstLog = new ListBox
        {
            Dock = DockStyle.Fill,
            BackColor = BgDark,
            ForeColor = TextMuted,
            BorderStyle = BorderStyle.None,
            Font = new Font("Consolas", 8.5f)
        };
        logPanel.Controls.Add(_lstLog);
        logPanel.Controls.Add(lblLogTitle);
        root.Controls.Add(logPanel, 0, 5);

        // Tray Icon
        var trayMenu = new ContextMenuStrip();
        trayMenu.Items.Add("Open Quartz", null, (_, _) => RestoreFromTray());
        trayMenu.Items.Add("Check Updates", null, async (_, _) => { RestoreFromTray(); await CheckUpdatesInteractiveAsync(false); });
        trayMenu.Items.Add("Exit", null, (_, _) => ExitApp());

        _trayIcon = new NotifyIcon
        {
            Icon = _appIcon,
            Text = "Quartz Host",
            Visible = true,
            ContextMenuStrip = trayMenu
        };
        _trayIcon.DoubleClick += (_, _) => RestoreFromTray();

        _server.ClientConnected += (name, ip) => Ui(() =>
        {
            _lblDevice.Text = $"{name} ({ip})";
            _lblDevice.ForeColor = StatusGreen;
            _btnDisconnect.Enabled = true;
        });

        _server.ClientDisconnected += _ => Ui(() =>
        {
            _lblDevice.Text = "Waiting for Quartz Android...";
            _lblDevice.ForeColor = TextMuted;
            _lblPps.Text = "0 pkt/s";
            _btnDisconnect.Enabled = false;
        });

        _server.PacketsPerSecondUpdated += pps => Ui(() => _lblPps.Text = $"{pps} pkt/s");
        _server.LogMessage += AppendLog;

        StartServices();
    }

    protected override void OnShown(EventArgs e)
    {
        base.OnShown(e);
        if (_config.AutoCheckUpdates && GitHubUpdateService.IsValidRepo(_config.GitHubRepo))
        {
            _ = CheckUpdatesInteractiveAsync(silentIfUpToDate: true);
        }
    }

    private async Task CheckUpdatesInteractiveAsync(bool silentIfUpToDate)
    {
        string repo = _txtRepo.Text.Trim();
        if (!GitHubUpdateService.IsValidRepo(repo))
        {
            if (!silentIfUpToDate)
            {
                _lblUpdateStatus.Text = "Введите репозиторий в формате owner/repo";
                _lblUpdateStatus.ForeColor = StatusRed;
            }
            return;
        }

        _btnCheckUpdate.Enabled = false;
        _lblUpdateStatus.Text = "Проверка GitHub Releases...";
        _lblUpdateStatus.ForeColor = TextMuted;

        var result = await _updater.CheckForUpdateAsync(repo);
        if (!result.Success)
        {
            _lblUpdateStatus.Text = result.Message;
            _lblUpdateStatus.ForeColor = StatusRed;
            _btnCheckUpdate.Enabled = true;
            return;
        }

        if (!result.UpdateAvailable || result.Update is null)
        {
            _lblUpdateStatus.Text = result.Message;
            _lblUpdateStatus.ForeColor = StatusGreen;
            _btnCheckUpdate.Enabled = true;
            return;
        }

        var upd = result.Update;
        _lblUpdateStatus.Text = $"Доступна версия v{upd.LatestVersion} ({upd.AssetName})";
        _lblUpdateStatus.ForeColor = AccentIce;
        AppendLog($"Update available: v{upd.LatestVersion}");

        string notes = string.IsNullOrWhiteSpace(upd.ReleaseNotes)
            ? "(без описания)"
            : (upd.ReleaseNotes.Length > 400 ? upd.ReleaseNotes[..400] + "..." : upd.ReleaseNotes);

        var confirm = MessageBox.Show(
            $"Найдена новая версия Quartz v{upd.LatestVersion} (текущая v{upd.CurrentVersion}).\n\n{notes}\n\nСкачать и установить сейчас?",
            "Обновление Quartz",
            MessageBoxButtons.YesNo,
            MessageBoxIcon.Information);

        if (confirm != DialogResult.Yes)
        {
            _btnCheckUpdate.Enabled = true;
            return;
        }

        try
        {
            _prgUpdate.Visible = true;
            _prgUpdate.Value = 0;
            _lblUpdateStatus.Text = "Загрузка обновления...";

            var progress = new Progress<DownloadProgress>(p =>
            {
                _prgUpdate.Value = p.Percent;
                double mb = p.BytesReceived / (1024.0 * 1024.0);
                _lblUpdateStatus.Text = $"Загрузка: {p.Percent}% ({mb:F1} МБ)";
            });

            string file = await _updater.DownloadAssetAsync(upd, progress);
            var (ok, msg) = GitHubUpdateService.ApplyUpdateAndRestart(file);
            if (!ok)
            {
                MessageBox.Show(msg, "Обновление Quartz", MessageBoxButtons.OK, MessageBoxIcon.Warning);
                _lblUpdateStatus.Text = "Требуется ручная установка";
                _lblUpdateStatus.ForeColor = StatusRed;
                _prgUpdate.Visible = false;
                _btnCheckUpdate.Enabled = true;
                return;
            }

            AppendLog(msg);
            ExitApp();
        }
        catch (Exception ex)
        {
            _lblUpdateStatus.Text = $"Ошибка загрузки: {ex.Message}";
            _lblUpdateStatus.ForeColor = StatusRed;
            _prgUpdate.Visible = false;
            _btnCheckUpdate.Enabled = true;
        }
    }

    private void StartServices()
    {
        try
        {
            _discovery.Start();
            _server.Start();
            _lblStatusBadge.Text = "● RUNNING";
            _lblStatusBadge.ForeColor = StatusGreen;
            _btnToggleServer.Text = "Stop";
        }
        catch (Exception ex)
        {
            _lblStatusBadge.Text = "● ERROR";
            _lblStatusBadge.ForeColor = StatusRed;
            AppendLog($"Start failed: {ex.Message}");
        }
    }

    private void StopServices()
    {
        _discovery.Stop();
        _server.Stop();
        _lblStatusBadge.Text = "● STOPPED";
        _lblStatusBadge.ForeColor = StatusRed;
        _btnToggleServer.Text = "Start";
    }

    private void ToggleServer()
    {
        if (_server.IsRunning) StopServices();
        else StartServices();
    }

    protected override void OnFormClosing(FormClosingEventArgs e)
    {
        if (!_exiting && _config.MinimizeToTray && e.CloseReason == CloseReason.UserClosing)
        {
            e.Cancel = true;
            Hide();
            _trayIcon.ShowBalloonTip(1500, "Quartz", "Работает в системном трее", ToolTipIcon.Info);
            return;
        }

        StopServices();
        _trayIcon.Visible = false;
        _trayIcon.Dispose();
        _appIcon.Dispose();
        base.OnFormClosing(e);
    }

    private void RestoreFromTray()
    {
        Show();
        WindowState = FormWindowState.Normal;
        Activate();
    }

    private void ExitApp()
    {
        _exiting = true;
        Close();
    }

    private void AppendLog(string message)
    {
        string line = $"[{DateTime.Now:HH:mm:ss}] {message}";
        Ui(() =>
        {
            _lstLog.Items.Add(line);
            while (_lstLog.Items.Count > 60) _lstLog.Items.RemoveAt(0);
            _lstLog.TopIndex = Math.Max(0, _lstLog.Items.Count - 1);
        });
    }

    private void Ui(Action action)
    {
        if (IsDisposed) return;
        if (InvokeRequired) { try { BeginInvoke(action); } catch { } }
        else action();
    }

    private static readonly string[] VirtualAdapterKeywords =
    {
        "vethernet", "wsl", "hyper-v", "virtualbox", "vmware", "radmin",
        "hamachi", "tailscale", "zerotier", "wireguard", "tap-", "tun", "loopback"
    };

    private static List<(string Ip, string Name, int Score)> GetRankedLanAddresses()
    {
        var list = new List<(string Ip, string Name, int Score)>();
        foreach (NetworkInterface ni in NetworkInterface.GetAllNetworkInterfaces())
        {
            if (ni.OperationalStatus != OperationalStatus.Up) continue;
            if (ni.NetworkInterfaceType is NetworkInterfaceType.Loopback or NetworkInterfaceType.Tunnel) continue;

            var props = ni.GetIPProperties();
            bool hasGateway = props.GatewayAddresses.Any(g =>
                g.Address.AddressFamily == AddressFamily.InterNetwork &&
                !g.Address.ToString().Equals("0.0.0.0", StringComparison.Ordinal));

            string combined = $"{ni.Name} {ni.Description}".ToLowerInvariant();
            bool isVirtual = VirtualAdapterKeywords.Any(k => combined.Contains(k));

            foreach (UnicastIPAddressInformation ua in props.UnicastAddresses)
            {
                if (ua.Address.AddressFamily != AddressFamily.InterNetwork) continue;
                string ip = ua.Address.ToString();
                if (ip.StartsWith("127.") || ip.StartsWith("169.254.")) continue;

                int score = 0;
                if (!isVirtual) score += 200;
                if (hasGateway) score += 100;
                if (ip.StartsWith("192.168.")) score += 70;
                else if (ip.StartsWith("10.")) score += 50;
                else if (ip.StartsWith("172.")) score += 40;
                if (ni.NetworkInterfaceType is NetworkInterfaceType.Ethernet or NetworkInterfaceType.Wireless80211) score += 30;

                list.Add((ip, ni.Name, score));
            }
        }
        return list.OrderByDescending(x => x.Score).ToList();
    }

    private static string GetPrimaryLanIp()
    {
        var ranked = GetRankedLanAddresses();
        return ranked.Count > 0 ? ranked[0].Ip : "";
    }

    private static string GetLocalAddressesText()
    {
        var ranked = GetRankedLanAddresses();
        if (ranked.Count == 0) return "No active LAN IPv4 found";
        return string.Join(Environment.NewLine, ranked.Take(2).Select(x => $"{x.Ip} ({x.Name})"));
    }

    private static Icon LoadAppIcon()
    {
        try
        {
            using Stream? s = typeof(MainForm).Assembly.GetManifestResourceStream("Quartz.Windows.Assets.quartz.ico");
            if (s is not null) return new Icon(s);
        }
        catch { }
        return SystemIcons.Application;
    }

    private static Panel CreateCard(int height) => new()
    {
        Dock = DockStyle.Top,
        Height = height,
        BackColor = CardDark,
        Margin = new Padding(0, 0, 0, 8)
    };

    private static Label CreateSectionTitle(string text) => new()
    {
        Text = text,
        Font = new Font("Segoe UI", 8f, FontStyle.Bold),
        ForeColor = AccentViolet,
        AutoSize = true
    };

    private static Button CreateAccentButton(string text, int w, int h)
    {
        var btn = new Button
        {
            Text = text,
            Size = new Size(w, h),
            BackColor = AccentViolet,
            ForeColor = Color.FromArgb(15, 17, 26),
            FlatStyle = FlatStyle.Flat,
            Font = new Font("Segoe UI", 9f, FontStyle.Bold),
            Cursor = Cursors.Hand
        };
        btn.FlatAppearance.BorderSize = 0;
        return btn;
    }

    private static Button CreateSecondaryButton(string text, int w, int h)
    {
        var btn = new Button
        {
            Text = text,
            Size = new Size(w, h),
            BackColor = Color.FromArgb(38, 44, 64),
            ForeColor = TextPrimary,
            FlatStyle = FlatStyle.Flat,
            Font = new Font("Segoe UI", 8.5f),
            Cursor = Cursors.Hand
        };
        btn.FlatAppearance.BorderSize = 0;
        return btn;
    }
}
