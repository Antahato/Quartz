using System.Runtime.InteropServices;

namespace Quartz.Windows.Input;

public sealed class Win32Input : IInputSink
{
    private const uint INPUT_MOUSE = 0;
    private const uint INPUT_KEYBOARD = 1;

    private const uint MOUSEEVENTF_MOVE = 0x0001;
    private const uint MOUSEEVENTF_LEFTDOWN = 0x0002;
    private const uint MOUSEEVENTF_LEFTUP = 0x0004;
    private const uint MOUSEEVENTF_RIGHTDOWN = 0x0008;
    private const uint MOUSEEVENTF_RIGHTUP = 0x0010;
    private const uint MOUSEEVENTF_MIDDLEDOWN = 0x0020;
    private const uint MOUSEEVENTF_MIDDLEUP = 0x0040;
    private const uint MOUSEEVENTF_WHEEL = 0x0800;
    private const uint MOUSEEVENTF_HWHEEL = 0x1000;

    private const uint KEYEVENTF_EXTENDEDKEY = 0x0001;
    private const uint KEYEVENTF_KEYUP = 0x0002;
    private const uint KEYEVENTF_UNICODE = 0x0004;

    private const uint MAPVK_VK_TO_VSC = 0;

    private readonly object _lock = new();
    private bool _leftDown;
    private bool _rightDown;
    private bool _middleDown;
    private readonly HashSet<ushort> _heldKeys = new();

    public float Sensitivity { get; set; } = 1.0f;

    [StructLayout(LayoutKind.Sequential)]
    public struct INPUT
    {
        public uint type;
        public InputUnion U;
    }

    [StructLayout(LayoutKind.Explicit)]
    public struct InputUnion
    {
        [FieldOffset(0)] public MOUSEINPUT mi;
        [FieldOffset(0)] public KEYBDINPUT ki;
        [FieldOffset(0)] public HARDWAREINPUT hi;
    }

    [StructLayout(LayoutKind.Sequential)]
    public struct MOUSEINPUT
    {
        public int dx;
        public int dy;
        public uint mouseData;
        public uint dwFlags;
        public uint time;
        public IntPtr dwExtraInfo;
    }

    [StructLayout(LayoutKind.Sequential)]
    public struct KEYBDINPUT
    {
        public ushort wVk;
        public ushort wScan;
        public uint dwFlags;
        public uint time;
        public IntPtr dwExtraInfo;
    }

    [StructLayout(LayoutKind.Sequential)]
    public struct HARDWAREINPUT
    {
        public uint uMsg;
        public ushort wParamL;
        public ushort wParamH;
    }

    [DllImport("user32.dll", SetLastError = true)]
    private static extern uint SendInput(uint nInputs, INPUT[] pInputs, int cbSize);

    [DllImport("user32.dll")]
    private static extern uint MapVirtualKeyW(uint uCode, uint uMapType);

    [DllImport("user32.dll", SetLastError = true)]
    private static extern bool LockWorkStation();

    private static void SendMouse(int dx, int dy, uint mouseData, uint flags)
    {
        var input = new INPUT
        {
            type = INPUT_MOUSE,
            U = new InputUnion
            {
                mi = new MOUSEINPUT
                {
                    dx = dx,
                    dy = dy,
                    mouseData = mouseData,
                    dwFlags = flags,
                    time = 0,
                    dwExtraInfo = IntPtr.Zero
                }
            }
        };

        SendInput(1, new[] { input }, Marshal.SizeOf<INPUT>());
    }

    private static bool IsExtendedKey(ushort vk) => vk is
        (>= 0x21 and <= 0x28) // PgUp, PgDn, End, Home, Left, Up, Right, Down
        or 0x2C // PrintScreen
        or 0x2D // Insert
        or 0x2E // Delete
        or 0x5B // LWin
        or 0x5C // RWin
        or 0x5D // Apps
        or 0x6F // Divide
        or 0x90 // NumLock
        or 0xA3 // RControl
        or 0xA5; // RMenu

    private static INPUT MakeKeyInput(ushort vk, bool keyUp)
    {
        ushort scan = (ushort)MapVirtualKeyW(vk, MAPVK_VK_TO_VSC);
        uint flags = (IsExtendedKey(vk) ? KEYEVENTF_EXTENDEDKEY : 0u) | (keyUp ? KEYEVENTF_KEYUP : 0u);
        return new INPUT
        {
            type = INPUT_KEYBOARD,
            U = new InputUnion
            {
                ki = new KEYBDINPUT
                {
                    wVk = vk,
                    wScan = scan,
                    dwFlags = flags,
                    time = 0,
                    dwExtraInfo = IntPtr.Zero
                }
            }
        };
    }

    private static INPUT MakeUnicodeInput(char ch, bool keyUp)
    {
        uint flags = KEYEVENTF_UNICODE | (keyUp ? KEYEVENTF_KEYUP : 0u);
        return new INPUT
        {
            type = INPUT_KEYBOARD,
            U = new InputUnion
            {
                ki = new KEYBDINPUT
                {
                    wVk = 0,
                    wScan = ch,
                    dwFlags = flags,
                    time = 0,
                    dwExtraInfo = IntPtr.Zero
                }
            }
        };
    }

    public void MoveMouse(short dx, short dy)
    {
        if (dx == 0 && dy == 0) return;

        int scaledDx = (int)MathF.Round(dx * Sensitivity);
        int scaledDy = (int)MathF.Round(dy * Sensitivity);
        if (scaledDx == 0 && dx != 0) scaledDx = Math.Sign(dx);
        if (scaledDy == 0 && dy != 0) scaledDy = Math.Sign(dy);

        SendMouse(scaledDx, scaledDy, 0, MOUSEEVENTF_MOVE);
    }

    public void MouseButton(MouseBtn button, MouseAction action)
    {
        lock (_lock)
        {
            (uint downFlag, uint upFlag) = button switch
            {
                MouseBtn.Left => (MOUSEEVENTF_LEFTDOWN, MOUSEEVENTF_LEFTUP),
                MouseBtn.Right => (MOUSEEVENTF_RIGHTDOWN, MOUSEEVENTF_RIGHTUP),
                MouseBtn.Middle => (MOUSEEVENTF_MIDDLEDOWN, MOUSEEVENTF_MIDDLEUP),
                _ => (0u, 0u)
            };

            if (downFlag == 0) return;

            switch (action)
            {
                case MouseAction.Down:
                    SetHeld(button, true);
                    SendMouse(0, 0, 0, downFlag);
                    break;
                case MouseAction.Up:
                    SetHeld(button, false);
                    SendMouse(0, 0, 0, upFlag);
                    break;
                case MouseAction.Click:
                    SendMouse(0, 0, 0, downFlag);
                    SendMouse(0, 0, 0, upFlag);
                    SetHeld(button, false);
                    break;
            }
        }
    }

    public void ScrollMouse(short dx, short dy)
    {
        if (dy != 0) SendMouse(0, 0, unchecked((uint)(dy * 12)), MOUSEEVENTF_WHEEL);
        if (dx != 0) SendMouse(0, 0, unchecked((uint)(dx * 12)), MOUSEEVENTF_HWHEEL);
    }

    public void SendUnicodeText(string text)
    {
        if (string.IsNullOrEmpty(text)) return;

        var list = new List<INPUT>(text.Length * 2);
        for (int i = 0; i < text.Length; i++)
        {
            char ch = text[i];
            if (ch == '\r')
            {
                if (i + 1 < text.Length && text[i + 1] == '\n') continue;
                list.Add(MakeKeyInput(0x0D, false));
                list.Add(MakeKeyInput(0x0D, true));
            }
            else if (ch == '\n')
            {
                list.Add(MakeKeyInput(0x0D, false));
                list.Add(MakeKeyInput(0x0D, true));
            }
            else if (ch == '\t')
            {
                list.Add(MakeKeyInput(0x09, false));
                list.Add(MakeKeyInput(0x09, true));
            }
            else if (ch == '\b')
            {
                list.Add(MakeKeyInput(0x08, false));
                list.Add(MakeKeyInput(0x08, true));
            }
            else
            {
                list.Add(MakeUnicodeInput(ch, false));
                list.Add(MakeUnicodeInput(ch, true));
            }
        }

        if (list.Count > 0)
        {
            var arr = list.ToArray();
            SendInput((uint)arr.Length, arr, Marshal.SizeOf<INPUT>());
        }
    }

    public void SendKey(ushort vk, KeyAction action)
    {
        if (vk == 0) return;
        lock (_lock)
        {
            switch (action)
            {
                case KeyAction.Down:
                    _heldKeys.Add(vk);
                    SendInput(1, new[] { MakeKeyInput(vk, false) }, Marshal.SizeOf<INPUT>());
                    break;
                case KeyAction.Up:
                    _heldKeys.Remove(vk);
                    SendInput(1, new[] { MakeKeyInput(vk, true) }, Marshal.SizeOf<INPUT>());
                    break;
                case KeyAction.Tap:
                    _heldKeys.Remove(vk);
                    var tap = new[] { MakeKeyInput(vk, false), MakeKeyInput(vk, true) };
                    SendInput((uint)tap.Length, tap, Marshal.SizeOf<INPUT>());
                    break;
            }
        }
    }

    public void SendKeyCombo(IReadOnlyList<ushort> vks)
    {
        if (vks is null || vks.Count == 0) return;

        var downs = new INPUT[vks.Count];
        var ups = new INPUT[vks.Count];
        for (int i = 0; i < vks.Count; i++)
        {
            downs[i] = MakeKeyInput(vks[i], false);
            ups[vks.Count - 1 - i] = MakeKeyInput(vks[i], true);
        }

        int size = Marshal.SizeOf<INPUT>();
        SendInput((uint)downs.Length, downs, size);
        if (vks.Count >= 2)
        {
            Thread.Sleep(20);
        }
        SendInput((uint)ups.Length, ups, size);
    }

    public void SendMediaAction(string action)
    {
        if (string.IsNullOrWhiteSpace(action)) return;
        switch (action.Trim().ToLowerInvariant())
        {
            case "play_pause": SendKey(0xB3, KeyAction.Tap); break;
            case "next": SendKey(0xB0, KeyAction.Tap); break;
            case "prev": SendKey(0xB1, KeyAction.Tap); break;
            case "stop": SendKey(0xB2, KeyAction.Tap); break;
            case "vol_up": SendKey(0xAF, KeyAction.Tap); break;
            case "vol_down": SendKey(0xAE, KeyAction.Tap); break;
            case "mute": SendKey(0xAD, KeyAction.Tap); break;
            case "seek_back": SendKey(0x25, KeyAction.Tap); break;
            case "seek_fwd": SendKey(0x27, KeyAction.Tap); break;
            case "fullscreen": SendKey(0x46, KeyAction.Tap); break;
            case "f11": SendKey(0x7A, KeyAction.Tap); break;
            case "space": SendKey(0x20, KeyAction.Tap); break;
            case "lock_pc": LockWorkStation(); break;
        }
    }

    public void ReleaseAll()
    {
        lock (_lock)
        {
            if (_leftDown) { _leftDown = false; SendMouse(0, 0, 0, MOUSEEVENTF_LEFTUP); }
            if (_rightDown) { _rightDown = false; SendMouse(0, 0, 0, MOUSEEVENTF_RIGHTUP); }
            if (_middleDown) { _middleDown = false; SendMouse(0, 0, 0, MOUSEEVENTF_MIDDLEUP); }

            if (_heldKeys.Count > 0)
            {
                var ups = _heldKeys.Select(vk => MakeKeyInput(vk, true)).ToArray();
                _heldKeys.Clear();
                SendInput((uint)ups.Length, ups, Marshal.SizeOf<INPUT>());
            }
        }
    }

    private void SetHeld(MouseBtn button, bool held)
    {
        switch (button)
        {
            case MouseBtn.Left: _leftDown = held; break;
            case MouseBtn.Right: _rightDown = held; break;
            case MouseBtn.Middle: _middleDown = held; break;
        }
    }
}
