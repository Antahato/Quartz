using System.Text.Json.Serialization;

namespace Quartz.Windows.Protocol;

public sealed class DiscoveryResponse
{
    [JsonPropertyName("magic")]
    public string Magic { get; set; } = "QUARTZ_HOST_V1";

    [JsonPropertyName("name")]
    public string Name { get; set; } = Environment.MachineName;

    [JsonPropertyName("version")]
    public string Version { get; set; } = "0.1.0";

    [JsonPropertyName("tcpPort")]
    public int TcpPort { get; set; } = 45679;

    [JsonPropertyName("udpPort")]
    public int UdpPort { get; set; } = 45680;

    [JsonPropertyName("pinRequired")]
    public bool PinRequired { get; set; } = true;

    [JsonPropertyName("vigem")]
    public bool Vigem { get; set; }

    [JsonPropertyName("proto")]
    public int Proto { get; set; } = 1;
}

public sealed class ControlEnvelope
{
    [JsonPropertyName("type")]
    public string? Type { get; set; }
}

public sealed class HelloMessage
{
    [JsonPropertyName("type")]
    public string Type { get; set; } = "hello";

    [JsonPropertyName("device")]
    public string? Device { get; set; }

    [JsonPropertyName("pin")]
    public string? Pin { get; set; }

    [JsonPropertyName("proto")]
    public int Proto { get; set; } = 1;
}

public sealed class WelcomeMessage
{
    [JsonPropertyName("type")]
    public string Type { get; set; } = "welcome";

    [JsonPropertyName("ok")]
    public bool Ok { get; set; }

    [JsonPropertyName("token")]
    public uint Token { get; set; }

    [JsonPropertyName("udpPort")]
    public int UdpPort { get; set; }

    [JsonPropertyName("name")]
    public string Name { get; set; } = Environment.MachineName;

    [JsonPropertyName("version")]
    public string Version { get; set; } = "0.1.0";

    [JsonPropertyName("vigem")]
    public bool Vigem { get; set; }

    [JsonPropertyName("error")]
    public string? Error { get; set; }
}

public sealed class PingMessage
{
    [JsonPropertyName("type")]
    public string Type { get; set; } = "ping";

    [JsonPropertyName("ts")]
    public long Ts { get; set; }
}

public sealed class PongMessage
{
    [JsonPropertyName("type")]
    public string Type { get; set; } = "pong";

    [JsonPropertyName("ts")]
    public long Ts { get; set; }
}

public sealed class KeyTextMessage
{
    [JsonPropertyName("type")]
    public string Type { get; set; } = "key_text";

    [JsonPropertyName("text")]
    public string? Text { get; set; }
}

public sealed class KeyEventMessage
{
    [JsonPropertyName("type")]
    public string Type { get; set; } = "key_event";

    [JsonPropertyName("vk")]
    public ushort Vk { get; set; }

    [JsonPropertyName("action")]
    public string? Action { get; set; }
}

public sealed class KeyComboMessage
{
    [JsonPropertyName("type")]
    public string Type { get; set; } = "key_combo";

    [JsonPropertyName("vks")]
    public ushort[]? Vks { get; set; }
}

public sealed class MediaMessage
{
    [JsonPropertyName("type")]
    public string Type { get; set; } = "media";

    [JsonPropertyName("action")]
    public string? Action { get; set; }
}
