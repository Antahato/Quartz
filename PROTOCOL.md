# Quartz Network Protocol (v1)

Shared contract between `Quartz` Windows Host (C# / .NET 10) and `Quartz` Android Client (Kotlin).

## 1. Ports & Transports

| Port  | Transport | Purpose |
|-------|-----------|---------|
| 45678 | UDP       | LAN auto-discovery (`QUARTZ_DISCOVER_V1`) |
| 45679 | TCP       | Reliable control channel (JSON lines, UTF-8, `\n`-delimited) |
| 45680 | UDP       | Low-latency realtime input (compact Little-Endian binary) |

## 2. LAN Discovery (UDP 45678)

Client broadcasts ASCII payload `QUARTZ_DISCOVER_V1` to `255.255.255.255:45678` and active IPv4 subnet broadcast addresses.

Server replies to sender endpoint with UTF-8 JSON:
```json
{
  "magic": "QUARTZ_HOST_V1",
  "name": "DESKTOP-PC",
  "version": "0.1.0",
  "tcpPort": 45679,
  "udpPort": 45680,
  "pinRequired": true,
  "vigem": false,
  "proto": 1
}
```

## 3. Reliable Control Channel (TCP 45679)

Every message is a single-line UTF-8 JSON object terminated by `\n`.

### Handshake
Client -> Server:
```json
{"type":"hello","device":"Pixel 8","pin":"4821","proto":1}
```

Server -> Client (success):
```json
{"type":"welcome","ok":true,"token":305419896,"udpPort":45680,"name":"DESKTOP-PC","version":"0.1.0","vigem":false,"error":null}
```

Server -> Client (auth failure, server then closes TCP):
```json
{"type":"welcome","ok":false,"token":0,"udpPort":0,"name":"DESKTOP-PC","version":"0.1.0","vigem":false,"error":"invalid_pin"}
```

### Keepalive
Client -> Server (every 3s):
```json
{"type":"ping","ts":1735174800000}
```
Server -> Client:
```json
{"type":"pong","ts":1735174800000}
```
If no TCP traffic arrives within 12 seconds, server closes the session, invalidates `token`, and calls `ReleaseAll()` to release any held buttons/keys/gamepad state.

### Reserved Phase 2 & 3 TCP Message Types
- `key_text`: `{"type":"key_text","text":"Привет"}`
- `key_event`: `{"type":"key_event","vk":13,"down":true}`
- `key_combo`: `{"type":"key_combo","vks":[17,67]}`
- `media`: `{"type":"media","action":"play_pause"}`
- `gamepad_mode`: `{"type":"gamepad_mode","mode":"auto"}`

## 4. Realtime Binary Channel (UDP 45680)

All multi-byte integers are **Little-Endian**.

### Common Header (7 bytes)
| Offset | Size | Type   | Field |
|--------|------|--------|-------|
| 0      | 4    | uint32 | `token` (issued in TCP `welcome`) |
| 4      | 1    | uint8  | `type` |
| 5      | 2    | uint16 | `seq` (monotonically increasing per session) |

### Packet Types
- `0x01` **MouseMove** (11B): Header + `[dx: int16][dy: int16]`
- `0x02` **MouseButton** (9B): Header + `[button: uint8 (0=L,1=R,2=M)][action: uint8 (0=Up,1=Down,2=Click)]`
- `0x03` **MouseScroll** (11B): Header + `[dx: int16][dy: int16]`
- `0x04` **GamepadState** (22B, Phase 3): Header + `[buttons: uint16][lx: int16][ly: int16][rx: int16][ry: int16][lt: uint8][rt: uint8][flags: uint8][reserved: uint16]`
