using Quartz.Windows.Protocol;

namespace Quartz.Windows.Input;

public enum MouseBtn : byte
{
    Left = 0,
    Right = 1,
    Middle = 2
}

public enum MouseAction : byte
{
    Up = 0,
    Down = 1,
    Click = 2
}

public enum KeyAction : byte
{
    Up = 0,
    Down = 1,
    Tap = 2
}

public interface IInputSink
{
    void MoveMouse(short dx, short dy);
    void MouseButton(MouseBtn button, MouseAction action);
    void ScrollMouse(short dx, short dy);
    void SendUnicodeText(string text);
    void SendKey(ushort vk, KeyAction action);
    void SendKeyCombo(IReadOnlyList<ushort> vks);
    void SendMediaAction(string action);
    void ReleaseAll();
}

public interface IGamepadBackend : IDisposable
{
    bool IsAvailable { get; }
    string BackendName { get; }
    void UpdateState(in GamepadStatePacket state);
    void Reset();
}
