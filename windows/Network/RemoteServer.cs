using System.Net;
using System.Net.Sockets;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using Quartz.Windows.Config;
using Quartz.Windows.Input;
using Quartz.Windows.Protocol;
using Quartz.Windows.Updater;

namespace Quartz.Windows.Network;

public sealed class RemoteServer : IDisposable
{
    private readonly AppConfig _config;
    private readonly IInputSink _input;
    private readonly object _sessionLock = new();

    private TcpListener? _tcpListener;
    private UdpClient? _udpClient;
    private CancellationTokenSource? _cts;

    private TcpClient? _activeClient;
    private uint _activeToken;
    private ushort? _lastSeq;
    private long _packetsThisSecond;

    public bool IsRunning => _cts is not null && !_cts.IsCancellationRequested;
    public string? ConnectedDeviceName { get; private set; }
    public string? ConnectedRemoteIp { get; private set; }

    public event Action<string, string>? ClientConnected;
    public event Action<string>? ClientDisconnected;
    public event Action<string>? LogMessage;
    public event Action<long>? PacketsPerSecondUpdated;

    public RemoteServer(AppConfig config, IInputSink input)
    {
        _config = config;
        _input = input;
    }

    public void Start()
    {
        Stop();
        _cts = new CancellationTokenSource();
        var ct = _cts.Token;

        _tcpListener = new TcpListener(IPAddress.Any, _config.TcpPort);
        _tcpListener.Start();

        _udpClient = new UdpClient();
        _udpClient.Client.SetSocketOption(SocketOptionLevel.Socket, SocketOptionName.ReuseAddress, true);
        _udpClient.Client.Bind(new IPEndPoint(IPAddress.Any, _config.UdpPort));

        Log($"Server started: TCP {_config.TcpPort}, UDP {_config.UdpPort}");

        _ = Task.Run(() => TcpAcceptLoopAsync(_tcpListener, ct));
        _ = Task.Run(() => UdpReceiveLoopAsync(_udpClient, ct));
        _ = Task.Run(() => StatsLoopAsync(ct));
    }

    public void Stop()
    {
        DisconnectCurrentClient("Server stopped");
        try { _cts?.Cancel(); } catch { }
        try { _tcpListener?.Stop(); } catch { }
        try { _udpClient?.Close(); _udpClient?.Dispose(); } catch { }
        _tcpListener = null;
        _udpClient = null;
        _cts?.Dispose();
        _cts = null;
        _input.ReleaseAll();
    }

    public void DisconnectCurrentClient(string reason = "Disconnected")
    {
        TcpClient? toClose = null;
        bool hadClient = false;

        lock (_sessionLock)
        {
            if (_activeClient is not null || _activeToken != 0) hadClient = true;
            toClose = _activeClient;
            _activeClient = null;
            _activeToken = 0;
            _lastSeq = null;
            ConnectedDeviceName = null;
            ConnectedRemoteIp = null;
        }

        try { toClose?.Close(); toClose?.Dispose(); } catch { }
        _input.ReleaseAll();

        if (hadClient)
        {
            Log($"Client disconnected: {reason}");
            ClientDisconnected?.Invoke(reason);
        }
    }

    private async Task TcpAcceptLoopAsync(TcpListener listener, CancellationToken ct)
    {
        while (!ct.IsCancellationRequested)
        {
            try
            {
                TcpClient client = await listener.AcceptTcpClientAsync(ct);
                client.NoDelay = true;
                _ = Task.Run(() => HandleTcpClientAsync(client, ct));
            }
            catch (OperationCanceledException) { break; }
            catch (ObjectDisposedException) { break; }
            catch (Exception ex)
            {
                if (!ct.IsCancellationRequested) Log($"TCP accept error: {ex.Message}");
            }
        }
    }

    private async Task HandleTcpClientAsync(TcpClient client, CancellationToken ct)
    {
        string remoteIp = (client.Client.RemoteEndPoint as IPEndPoint)?.Address.ToString() ?? "unknown";
        uint myToken = 0;

        try
        {
            using var stream = client.GetStream();
            using var reader = new StreamReader(stream, Encoding.UTF8, false, 4096, leaveOpen: true);
            using var writer = new StreamWriter(stream, new UTF8Encoding(false), 1024, leaveOpen: true) { AutoFlush = true };

            string? firstLine = await ReadLineWithTimeoutAsync(reader, TimeSpan.FromSeconds(5), ct);
            if (string.IsNullOrWhiteSpace(firstLine)) { client.Close(); return; }

            HelloMessage? hello = JsonSerializer.Deserialize<HelloMessage>(firstLine);
            if (hello is null || !string.Equals(hello.Type, "hello", StringComparison.Ordinal)) { client.Close(); return; }

            if (_config.RequirePin && !string.Equals(hello.Pin?.Trim(), _config.Pin, StringComparison.Ordinal))
            {
                var reject = new WelcomeMessage
                {
                    Ok = false,
                    Token = 0,
                    UdpPort = 0,
                    Name = Environment.MachineName,
                    Version = GitHubUpdateService.CurrentVersion,
                    Vigem = false,
                    Error = "invalid_pin"
                };
                await writer.WriteLineAsync(JsonSerializer.Serialize(reject));
                Log($"Rejected {remoteIp}: invalid PIN");
                client.Close();
                return;
            }

            myToken = GenerateNonZeroToken();
            string deviceName = string.IsNullOrWhiteSpace(hello.Device) ? "Android Device" : hello.Device.Trim();

            TcpClient? previous;
            lock (_sessionLock)
            {
                previous = _activeClient;
                _activeClient = client;
                _activeToken = myToken;
                _lastSeq = null;
                ConnectedDeviceName = deviceName;
                ConnectedRemoteIp = remoteIp;
            }
            if (previous is not null)
            {
                _input.ReleaseAll();
                try { previous.Close(); previous.Dispose(); } catch { }
            }

            var welcome = new WelcomeMessage
            {
                Ok = true,
                Token = myToken,
                UdpPort = _config.UdpPort,
                Name = Environment.MachineName,
                Version = GitHubUpdateService.CurrentVersion,
                Vigem = false,
                Error = null
            };
            await writer.WriteLineAsync(JsonSerializer.Serialize(welcome));

            Log($"Connected: {deviceName} ({remoteIp})");
            ClientConnected?.Invoke(deviceName, remoteIp);

            while (!ct.IsCancellationRequested)
            {
                string? line = await ReadLineWithTimeoutAsync(reader, TimeSpan.FromSeconds(12), ct);
                if (line is null) break;
                if (string.IsNullOrWhiteSpace(line)) continue;

                ControlEnvelope? env = JsonSerializer.Deserialize<ControlEnvelope>(line);
                switch (env?.Type)
                {
                    case "ping":
                    {
                        var ping = JsonSerializer.Deserialize<PingMessage>(line);
                        var pong = new PongMessage { Ts = ping?.Ts ?? 0 };
                        await writer.WriteLineAsync(JsonSerializer.Serialize(pong));
                        break;
                    }
                    case "key_text":
                    {
                        var msg = JsonSerializer.Deserialize<KeyTextMessage>(line);
                        if (!string.IsNullOrEmpty(msg?.Text))
                        {
                            _input.SendUnicodeText(msg.Text);
                        }
                        break;
                    }
                    case "key_event":
                    {
                        var msg = JsonSerializer.Deserialize<KeyEventMessage>(line);
                        if (msg is not null && msg.Vk != 0)
                        {
                            KeyAction act = msg.Action?.ToLowerInvariant() switch
                            {
                                "down" => KeyAction.Down,
                                "up" => KeyAction.Up,
                                _ => KeyAction.Tap
                            };
                            _input.SendKey(msg.Vk, act);
                        }
                        break;
                    }
                    case "key_combo":
                    {
                        var msg = JsonSerializer.Deserialize<KeyComboMessage>(line);
                        if (msg?.Vks is { Length: > 0 })
                        {
                            _input.SendKeyCombo(msg.Vks);
                        }
                        break;
                    }
                    case "media":
                    {
                        var msg = JsonSerializer.Deserialize<MediaMessage>(line);
                        if (!string.IsNullOrWhiteSpace(msg?.Action))
                        {
                            _input.SendMediaAction(msg.Action);
                        }
                        break;
                    }
                }
            }
        }
        catch (OperationCanceledException) { }
        catch (Exception ex)
        {
            if (!ct.IsCancellationRequested) Log($"TCP session ended ({remoteIp}): {ex.Message}");
        }
        finally
        {
            bool wasActive = false;
            lock (_sessionLock)
            {
                if (_activeToken == myToken && myToken != 0)
                {
                    _activeClient = null;
                    _activeToken = 0;
                    _lastSeq = null;
                    ConnectedDeviceName = null;
                    ConnectedRemoteIp = null;
                    wasActive = true;
                }
            }

            try { client.Close(); client.Dispose(); } catch { }

            if (wasActive)
            {
                _input.ReleaseAll();
                Log($"Client disconnected ({remoteIp})");
                ClientDisconnected?.Invoke("Connection closed");
            }
        }
    }

    private async Task UdpReceiveLoopAsync(UdpClient udp, CancellationToken ct)
    {
        while (!ct.IsCancellationRequested)
        {
            try
            {
                UdpReceiveResult result = await udp.ReceiveAsync(ct);
                if (!BinaryPacket.TryParse(result.Buffer, out ParsedPacket packet)) continue;

                bool accepted = false;
                lock (_sessionLock)
                {
                    if (_activeToken != 0 && packet.Token == _activeToken && BinaryPacket.IsNewerSequence(packet.Sequence, _lastSeq))
                    {
                        _lastSeq = packet.Sequence;
                        accepted = true;
                    }
                }

                if (!accepted) continue;

                Interlocked.Increment(ref _packetsThisSecond);

                switch (packet.Type)
                {
                    case PacketType.MouseMove: _input.MoveMouse(packet.Dx, packet.Dy); break;
                    case PacketType.MouseButton: _input.MouseButton(packet.Button, packet.Action); break;
                    case PacketType.MouseScroll: _input.ScrollMouse(packet.Dx, packet.Dy); break;
                    case PacketType.GamepadState: break;
                }
            }
            catch (OperationCanceledException) { break; }
            catch (ObjectDisposedException) { break; }
            catch (Exception ex)
            {
                if (!ct.IsCancellationRequested) Log($"UDP receive error: {ex.Message}");
            }
        }
    }

    private async Task StatsLoopAsync(CancellationToken ct)
    {
        while (!ct.IsCancellationRequested)
        {
            try
            {
                await Task.Delay(1000, ct);
                long pps = Interlocked.Exchange(ref _packetsThisSecond, 0);
                PacketsPerSecondUpdated?.Invoke(pps);
            }
            catch (OperationCanceledException) { break; }
        }
    }

    private static async Task<string?> ReadLineWithTimeoutAsync(StreamReader reader, TimeSpan timeout, CancellationToken ct)
    {
        using var timeoutCts = CancellationTokenSource.CreateLinkedTokenSource(ct);
        timeoutCts.CancelAfter(timeout);
        try { return await reader.ReadLineAsync(timeoutCts.Token); }
        catch (OperationCanceledException) when (!ct.IsCancellationRequested) { return null; }
    }

    private static uint GenerateNonZeroToken()
    {
        Span<byte> buf = stackalloc byte[4];
        uint val;
        do
        {
            RandomNumberGenerator.Fill(buf);
            val = BitConverter.ToUInt32(buf);
        } while (val == 0);
        return val;
    }

    private void Log(string message) => LogMessage?.Invoke(message);

    public void Dispose() => Stop();
}
