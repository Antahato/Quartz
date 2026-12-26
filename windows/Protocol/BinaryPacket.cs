using System.Buffers.Binary;
using Quartz.Windows.Input;

namespace Quartz.Windows.Protocol;

public enum PacketType : byte
{
    MouseMove = 0x01,
    MouseButton = 0x02,
    MouseScroll = 0x03,
    GamepadState = 0x04
}

public readonly struct GamepadStatePacket
{
    public ushort Buttons { get; init; }
    public short LeftX { get; init; }
    public short LeftY { get; init; }
    public short RightX { get; init; }
    public short RightY { get; init; }
    public byte LeftTrigger { get; init; }
    public byte RightTrigger { get; init; }
    public byte Flags { get; init; }
}

public readonly struct ParsedPacket
{
    public uint Token { get; init; }
    public PacketType Type { get; init; }
    public ushort Sequence { get; init; }

    public short Dx { get; init; }
    public short Dy { get; init; }

    public MouseBtn Button { get; init; }
    public MouseAction Action { get; init; }

    public GamepadStatePacket Gamepad { get; init; }
}

public static class BinaryPacket
{
    public const int HeaderSize = 7;

    public static bool IsNewerSequence(ushort incoming, ushort? last)
    {
        if (last is null) return true;
        return (short)(incoming - last.Value) > 0;
    }

    public static bool TryParse(ReadOnlySpan<byte> data, out ParsedPacket packet)
    {
        packet = default;
        if (data.Length < HeaderSize) return false;

        uint token = BinaryPrimitives.ReadUInt32LittleEndian(data.Slice(0, 4));
        byte rawType = data[4];
        ushort seq = BinaryPrimitives.ReadUInt16LittleEndian(data.Slice(5, 2));

        switch ((PacketType)rawType)
        {
            case PacketType.MouseMove:
                if (data.Length < 11) return false;
                packet = new ParsedPacket
                {
                    Token = token,
                    Type = PacketType.MouseMove,
                    Sequence = seq,
                    Dx = BinaryPrimitives.ReadInt16LittleEndian(data.Slice(7, 2)),
                    Dy = BinaryPrimitives.ReadInt16LittleEndian(data.Slice(9, 2))
                };
                return true;

            case PacketType.MouseButton:
                if (data.Length < 9) return false;
                if (data[7] > 2 || data[8] > 2) return false;
                packet = new ParsedPacket
                {
                    Token = token,
                    Type = PacketType.MouseButton,
                    Sequence = seq,
                    Button = (MouseBtn)data[7],
                    Action = (MouseAction)data[8]
                };
                return true;

            case PacketType.MouseScroll:
                if (data.Length < 11) return false;
                packet = new ParsedPacket
                {
                    Token = token,
                    Type = PacketType.MouseScroll,
                    Sequence = seq,
                    Dx = BinaryPrimitives.ReadInt16LittleEndian(data.Slice(7, 2)),
                    Dy = BinaryPrimitives.ReadInt16LittleEndian(data.Slice(9, 2))
                };
                return true;

            case PacketType.GamepadState:
                if (data.Length < 22) return false;
                packet = new ParsedPacket
                {
                    Token = token,
                    Type = PacketType.GamepadState,
                    Sequence = seq,
                    Gamepad = new GamepadStatePacket
                    {
                        Buttons = BinaryPrimitives.ReadUInt16LittleEndian(data.Slice(7, 2)),
                        LeftX = BinaryPrimitives.ReadInt16LittleEndian(data.Slice(9, 2)),
                        LeftY = BinaryPrimitives.ReadInt16LittleEndian(data.Slice(11, 2)),
                        RightX = BinaryPrimitives.ReadInt16LittleEndian(data.Slice(13, 2)),
                        RightY = BinaryPrimitives.ReadInt16LittleEndian(data.Slice(15, 2)),
                        LeftTrigger = data[17],
                        RightTrigger = data[18],
                        Flags = data[19]
                    }
                };
                return true;

            default:
                return false;
        }
    }
}
