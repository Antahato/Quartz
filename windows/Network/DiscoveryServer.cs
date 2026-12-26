using System.Net;
using System.Net.Sockets;
using System.Text;
using System.Text.Json;
using Quartz.Windows.Config;
using Quartz.Windows.Protocol;
using Quartz.Windows.Updater;

namespace Quartz.Windows.Network;

public sealed class DiscoveryServer : IDisposable
{
    public const string DiscoverMagic = "QUARTZ_DISCOVER_V1";

    private readonly AppConfig _config;
    private readonly Action<string>? _log;
    private UdpClient? _udp;
    private CancellationTokenSource? _cts;

    public DiscoveryServer(AppConfig config, Action<string>? log = null)
    {
        _config = config;
        _log = log;
    }

    public void Start()
    {
        Stop();
        _cts = new CancellationTokenSource();
        _udp = new UdpClient();
        _udp.Client.SetSocketOption(SocketOptionLevel.Socket, SocketOptionName.ReuseAddress, true);
        _udp.Client.Bind(new IPEndPoint(IPAddress.Any, _config.DiscoveryPort));
        _ = Task.Run(() => ListenLoopAsync(_udp, _cts.Token));
        _log?.Invoke($"Discovery listening on UDP {_config.DiscoveryPort}");
    }

    private async Task ListenLoopAsync(UdpClient udp, CancellationToken ct)
    {
        while (!ct.IsCancellationRequested)
        {
            try
            {
                UdpReceiveResult result = await udp.ReceiveAsync(ct);
                string msg = Encoding.UTF8.GetString(result.Buffer).Trim();
                if (!string.Equals(msg, DiscoverMagic, StringComparison.Ordinal))
                {
                    continue;
                }

                var response = new DiscoveryResponse
                {
                    Name = Environment.MachineName,
                    Version = GitHubUpdateService.CurrentVersion,
                    TcpPort = _config.TcpPort,
                    UdpPort = _config.UdpPort,
                    PinRequired = _config.RequirePin,
                    Vigem = false,
                    Proto = 1
                };

                byte[] payload = JsonSerializer.SerializeToUtf8Bytes(response);
                await udp.SendAsync(payload, payload.Length, result.RemoteEndPoint);
            }
            catch (OperationCanceledException)
            {
                break;
            }
            catch (ObjectDisposedException)
            {
                break;
            }
            catch (Exception ex)
            {
                if (!ct.IsCancellationRequested)
                {
                    _log?.Invoke($"Discovery error: {ex.Message}");
                    await Task.Delay(250, ct).ConfigureAwait(false);
                }
            }
        }
    }

    public void Stop()
    {
        try { _cts?.Cancel(); } catch { }
        try { _udp?.Close(); _udp?.Dispose(); } catch { }
        _udp = null;
        _cts?.Dispose();
        _cts = null;
    }

    public void Dispose() => Stop();
}
