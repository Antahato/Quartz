using System.Buffers.Binary;
using System.Net.Sockets;
using System.Runtime.InteropServices;
using System.Text;
using System.Text.Json;
using Quartz.Windows.Config;
using Quartz.Windows.Input;
using Quartz.Windows.Network;
using Quartz.Windows.Protocol;
using Quartz.Windows.Updater;

int passed = 0;

void Assert(bool condition, string name)
{
    if (!condition)
    {
        Console.Error.WriteLine($"[FAIL] {name}");
        Environment.Exit(1);
    }
    passed++;
    Console.WriteLine($"[PASS] {name}");
}

// 1. Win32 INPUT struct size on x64
if (Environment.Is64BitProcess)
{
    int inputSize = Marshal.SizeOf<Win32Input.INPUT>();
    Assert(inputSize == 40, $"Win32Input.INPUT size == 40 on x64 (actual: {inputSize})");
}

// 2. BinaryPacket parsing tests
{
    byte[] buf = new byte[11];
    BinaryPrimitives.WriteUInt32LittleEndian(buf.AsSpan(0, 4), 0x12345678u);
    buf[4] = (byte)PacketType.MouseMove;
    BinaryPrimitives.WriteUInt16LittleEndian(buf.AsSpan(5, 2), 42);
    BinaryPrimitives.WriteInt16LittleEndian(buf.AsSpan(7, 2), -15);
    BinaryPrimitives.WriteInt16LittleEndian(buf.AsSpan(9, 2), 27);

    Assert(BinaryPacket.TryParse(buf, out var p), "Parse MouseMove");
    Assert(p.Token == 0x12345678u && p.Type == PacketType.MouseMove && p.Sequence == 42 && p.Dx == -15 && p.Dy == 27, "MouseMove fields match");
    Assert(!BinaryPacket.TryParse(buf.AsSpan(0, 8), out _), "Reject truncated MouseMove");
}

{
    byte[] buf = new byte[9];
    BinaryPrimitives.WriteUInt32LittleEndian(buf.AsSpan(0, 4), 99u);
    buf[4] = (byte)PacketType.MouseButton;
    BinaryPrimitives.WriteUInt16LittleEndian(buf.AsSpan(5, 2), 7);
    buf[7] = (byte)MouseBtn.Right;
    buf[8] = (byte)MouseAction.Click;

    Assert(BinaryPacket.TryParse(buf, out var p) && p.Button == MouseBtn.Right && p.Action == MouseAction.Click, "Parse MouseButton");
}

{
    byte[] buf = new byte[22];
    BinaryPrimitives.WriteUInt32LittleEndian(buf.AsSpan(0, 4), 77u);
    buf[4] = (byte)PacketType.GamepadState;
    BinaryPrimitives.WriteUInt16LittleEndian(buf.AsSpan(5, 2), 100);
    BinaryPrimitives.WriteUInt16LittleEndian(buf.AsSpan(7, 2), 0xA001);
    BinaryPrimitives.WriteInt16LittleEndian(buf.AsSpan(9, 2), -32000);
    BinaryPrimitives.WriteInt16LittleEndian(buf.AsSpan(11, 2), 16000);
    buf[17] = 200;
    buf[18] = 255;

    Assert(BinaryPacket.TryParse(buf, out var p) && p.Gamepad.Buttons == 0xA001 && p.Gamepad.LeftX == -32000 && p.Gamepad.LeftTrigger == 200 && p.Gamepad.RightTrigger == 255, "Parse GamepadState");
}

// 3. Sequence wraparound tests
Assert(BinaryPacket.IsNewerSequence(0, null), "Seq null -> 0 accepted");
Assert(BinaryPacket.IsNewerSequence(0, 65535), "Seq wraparound 65535 -> 0 accepted");
Assert(BinaryPacket.IsNewerSequence(1, 65534), "Seq wraparound 65534 -> 1 accepted");
Assert(!BinaryPacket.IsNewerSequence(3, 5), "Seq stale 5 -> 3 rejected");
Assert(!BinaryPacket.IsNewerSequence(5, 5), "Seq duplicate 5 -> 5 rejected");

// 4. GitHubUpdateService SemVer & Release JSON tests
Assert(GitHubUpdateService.IsValidRepo("user/Quartz"), "Valid repo owner/repo");
Assert(!GitHubUpdateService.IsValidRepo("invalid-repo"), "Invalid repo rejected");
Assert(!GitHubUpdateService.IsValidRepo("a/b/c"), "Repo with 2 slashes rejected");

Assert(GitHubUpdateService.IsNewerVersion("v0.2.0", "0.1.0"), "SemVer v0.2.0 > 0.1.0");
Assert(GitHubUpdateService.IsNewerVersion("0.10.0", "0.2.0"), "SemVer 0.10.0 > 0.2.0");
Assert(!GitHubUpdateService.IsNewerVersion("v0.1.0", "0.1.0"), "SemVer v0.1.0 == 0.1.0");
Assert(GitHubUpdateService.IsNewerVersion("1.0.0", "1.0.0-beta"), "SemVer stable > prerelease");

{
    const string mockRelease = """
    {
      "tag_name": "v0.2.0",
      "body": "Added keyboard & media",
      "html_url": "https://github.com/user/Quartz/releases/tag/v0.2.0",
      "assets": [
        { "name": "Quartz-android.apk", "browser_download_url": "https://github.com/user/Quartz/releases/download/v0.2.0/Quartz-android.apk", "size": 4000000 },
        { "name": "Quartz-windows-x64.zip", "browser_download_url": "https://github.com/user/Quartz/releases/download/v0.2.0/Quartz-windows-x64.zip", "size": 2500000 }
      ]
    }
    """;
    var res = GitHubUpdateService.ParseReleaseJson(mockRelease, "0.1.0");
    Assert(res.Success && res.UpdateAvailable && res.Update?.AssetName == "Quartz-windows-x64.zip" && res.Update.LatestVersion == "0.2.0", "GitHub release picks Windows zip over APK");
}

{
    const string insecureRelease = """
    {
      "tag_name": "v0.2.0",
      "assets": [
        { "name": "Quartz-win.zip", "browser_download_url": "http://insecure.example.com/Quartz.zip", "size": 100 }
      ]
    }
    """;
    var res = GitHubUpdateService.ParseReleaseJson(insecureRelease, "0.1.0");
    Assert(!res.Success && res.Update is null, "GitHub updater rejects non-HTTPS asset URL");
}

// 5. Loopback Integration Test
var cfg = new AppConfig
{
    Pin = "4821",
    RequirePin = true,
    DiscoveryPort = 46678,
    TcpPort = 46679,
    UdpPort = 46680
};

var sink = new FakeInputSink();
using var discovery = new DiscoveryServer(cfg);
using var server = new RemoteServer(cfg, sink);
discovery.Start();
server.Start();

await Task.Delay(150);

// 5a. UDP Discovery
using (var udp = new UdpClient())
{
    byte[] probe = Encoding.UTF8.GetBytes(DiscoveryServer.DiscoverMagic);
    await udp.SendAsync(probe, probe.Length, "127.0.0.1", cfg.DiscoveryPort);
    var resTask = udp.ReceiveAsync();
    Assert(await Task.WhenAny(resTask, Task.Delay(2000)) == resTask, "UDP discovery responded");
    var resp = JsonSerializer.Deserialize<DiscoveryResponse>(Encoding.UTF8.GetString(resTask.Result.Buffer));
    Assert(resp is not null && resp.Magic == "QUARTZ_HOST_V1" && resp.TcpPort == cfg.TcpPort && resp.UdpPort == cfg.UdpPort, "UDP discovery payload valid");
}

// 5b. TCP Wrong PIN rejected
using (var badTcp = new TcpClient())
{
    await badTcp.ConnectAsync("127.0.0.1", cfg.TcpPort);
    using var w = new StreamWriter(badTcp.GetStream(), new UTF8Encoding(false)) { AutoFlush = true };
    using var r = new StreamReader(badTcp.GetStream(), Encoding.UTF8);
    await w.WriteLineAsync(JsonSerializer.Serialize(new HelloMessage { Device = "TestPhone", Pin = "0000" }));
    string? line = await r.ReadLineAsync();
    var welcome = JsonSerializer.Deserialize<WelcomeMessage>(line ?? "");
    Assert(welcome is not null && !welcome.Ok && welcome.Error == "invalid_pin", "TCP wrong PIN rejected");
}

// 5c. TCP Right PIN + UDP packets + ping/pong + disconnect ReleaseAll
using (var tcp = new TcpClient())
{
    await tcp.ConnectAsync("127.0.0.1", cfg.TcpPort);
    using var w = new StreamWriter(tcp.GetStream(), new UTF8Encoding(false)) { AutoFlush = true };
    using var r = new StreamReader(tcp.GetStream(), Encoding.UTF8);

    await w.WriteLineAsync(JsonSerializer.Serialize(new HelloMessage { Device = "TestPhone", Pin = "4821" }));
    string? welcomeLine = await r.ReadLineAsync();
    var welcome = JsonSerializer.Deserialize<WelcomeMessage>(welcomeLine ?? "");
    Assert(welcome is not null && welcome.Ok && welcome.Token != 0, "TCP right PIN accepted with non-zero token");
    uint token = welcome!.Token;

    using var udp = new UdpClient();
    byte[] badPkt = BuildMove(token ^ 0xFFu, 1, 100, 100);
    await udp.SendAsync(badPkt, badPkt.Length, "127.0.0.1", cfg.UdpPort);

    byte[] move1 = BuildMove(token, 1, 12, -8);
    await udp.SendAsync(move1, move1.Length, "127.0.0.1", cfg.UdpPort);

    byte[] btn2 = BuildButton(token, 2, MouseBtn.Left, MouseAction.Down);
    await udp.SendAsync(btn2, btn2.Length, "127.0.0.1", cfg.UdpPort);

    byte[] stale = BuildMove(token, 1, 99, 99);
    await udp.SendAsync(stale, stale.Length, "127.0.0.1", cfg.UdpPort);

    byte[] scroll3 = BuildScroll(token, 3, 0, 5);
    await udp.SendAsync(scroll3, scroll3.Length, "127.0.0.1", cfg.UdpPort);

    await Task.Delay(200);

    Assert(sink.MoveEvents.Count == 1 && sink.MoveEvents[0] == (12, -8), "UDP valid move delivered & bad-token/stale dropped");
    Assert(sink.ButtonEvents.Count == 1 && sink.ButtonEvents[0] == (MouseBtn.Left, MouseAction.Down), "UDP button down delivered");
    Assert(sink.ScrollEvents.Count == 1 && sink.ScrollEvents[0] == (0, 5), "UDP scroll delivered");

    await w.WriteLineAsync(JsonSerializer.Serialize(new PingMessage { Ts = 123456789 }));
    string? pongLine = await r.ReadLineAsync();
    var pong = JsonSerializer.Deserialize<PongMessage>(pongLine ?? "");
    Assert(pong is not null && pong.Type == "pong" && pong.Ts == 123456789, "TCP ping/pong works");

    // Phase 2: Keyboard & Media over TCP
    await w.WriteLineAsync(JsonSerializer.Serialize(new KeyTextMessage { Text = "Привет Quartz!" }));
    await w.WriteLineAsync(JsonSerializer.Serialize(new KeyEventMessage { Vk = 0x0D, Action = "tap" }));
    await w.WriteLineAsync(JsonSerializer.Serialize(new KeyComboMessage { Vks = new ushort[] { 0xA2, 0x43 } }));
    await w.WriteLineAsync(JsonSerializer.Serialize(new MediaMessage { Action = "play_pause" }));
    await w.WriteLineAsync(JsonSerializer.Serialize(new MediaMessage { Action = "vol_up" }));

    await Task.Delay(150);

    Assert(sink.UnicodeTexts.Count == 1 && sink.UnicodeTexts[0] == "Привет Quartz!", "TCP key_text Cyrillic delivered");
    Assert(sink.KeyEvents.Count == 1 && sink.KeyEvents[0] == (0x0D, KeyAction.Tap), "TCP key_event delivered");
    Assert(sink.KeyCombos.Count == 1 && sink.KeyCombos[0].SequenceEqual(new ushort[] { 0xA2, 0x43 }), "TCP key_combo Ctrl+C delivered");
    Assert(sink.MediaActions.Count == 2 && sink.MediaActions[0] == "play_pause" && sink.MediaActions[1] == "vol_up", "TCP media actions delivered");
}

await Task.Delay(250);
Assert(sink.ReleaseAllCount >= 1, "TCP disconnect triggered ReleaseAll()");

Console.WriteLine($"\nAll {passed} tests passed!");

static byte[] BuildMove(uint token, ushort seq, short dx, short dy)
{
    byte[] b = new byte[11];
    BinaryPrimitives.WriteUInt32LittleEndian(b.AsSpan(0, 4), token);
    b[4] = (byte)PacketType.MouseMove;
    BinaryPrimitives.WriteUInt16LittleEndian(b.AsSpan(5, 2), seq);
    BinaryPrimitives.WriteInt16LittleEndian(b.AsSpan(7, 2), dx);
    BinaryPrimitives.WriteInt16LittleEndian(b.AsSpan(9, 2), dy);
    return b;
}

static byte[] BuildButton(uint token, ushort seq, MouseBtn btn, MouseAction act)
{
    byte[] b = new byte[9];
    BinaryPrimitives.WriteUInt32LittleEndian(b.AsSpan(0, 4), token);
    b[4] = (byte)PacketType.MouseButton;
    BinaryPrimitives.WriteUInt16LittleEndian(b.AsSpan(5, 2), seq);
    b[7] = (byte)btn;
    b[8] = (byte)act;
    return b;
}

static byte[] BuildScroll(uint token, ushort seq, short dx, short dy)
{
    byte[] b = new byte[11];
    BinaryPrimitives.WriteUInt32LittleEndian(b.AsSpan(0, 4), token);
    b[4] = (byte)PacketType.MouseScroll;
    BinaryPrimitives.WriteUInt16LittleEndian(b.AsSpan(5, 2), seq);
    BinaryPrimitives.WriteInt16LittleEndian(b.AsSpan(7, 2), dx);
    BinaryPrimitives.WriteInt16LittleEndian(b.AsSpan(9, 2), dy);
    return b;
}

sealed class FakeInputSink : IInputSink
{
    public List<(short dx, short dy)> MoveEvents { get; } = new();
    public List<(MouseBtn btn, MouseAction act)> ButtonEvents { get; } = new();
    public List<(short dx, short dy)> ScrollEvents { get; } = new();
    public List<string> UnicodeTexts { get; } = new();
    public List<(ushort vk, KeyAction act)> KeyEvents { get; } = new();
    public List<ushort[]> KeyCombos { get; } = new();
    public List<string> MediaActions { get; } = new();
    public int ReleaseAllCount { get; private set; }

    public void MoveMouse(short dx, short dy) => MoveEvents.Add((dx, dy));
    public void MouseButton(MouseBtn button, MouseAction action) => ButtonEvents.Add((button, action));
    public void ScrollMouse(short dx, short dy) => ScrollEvents.Add((dx, dy));
    public void SendUnicodeText(string text) => UnicodeTexts.Add(text);
    public void SendKey(ushort vk, KeyAction action) => KeyEvents.Add((vk, action));
    public void SendKeyCombo(IReadOnlyList<ushort> vks) => KeyCombos.Add(vks.ToArray());
    public void SendMediaAction(string action) => MediaActions.Add(action);
    public void ReleaseAll() => ReleaseAllCount++;
}
