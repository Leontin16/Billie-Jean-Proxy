# Billie Jean Proxy

[![Android](https://img.shields.io/badge/Platform-Android-green.svg)](https://developer.android.com)
[![License](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

**Billie Jean Proxy** is an experimental Android VPN application that attempts to combine ideas from **GoodbyeDPI** and a **masquerading TCP proxy** to bypass Deep Packet Inspection (DPI). It intercepts all TCP traffic from the device, establishes a direct outbound socket (protected from the VPN tunnel), and forwards data bidirectionally. The goal is to hide the original connection metadata and make traffic look like a normal TLS‑encrypted stream.

> ⚠️ **This is a proof‑of‑concept, not a production‑ready tool.** It has serious stability issues, lacks a proper TCP stack, and can crash or leak traffic. Use at your own risk. (Im joking tbh, this piece of shit aint working at all)

---

## Features

- Full‑device VPN tunnel (via Android `VpnService`)
- Intercepts **only TCP** packets (IPv4)
- Handles SYN, SYN‑ACK, ACK, FIN, RST flags
- Creates a real socket to the destination server (protected from the VPN)
- Forwards data between the client and the remote server
- Implements basic sequence number tracking (enough for simple flows)

---

## How It Works

1. The app starts a `VpnService`, configures a TUN interface, and routes all traffic through it.
2. Packets are read from the TUN interface and parsed in `PacketProcessor`.
3. If a **SYN** packet is detected:
   - A background thread connects to the destination IP:port using a regular Java `Socket`.
   - The socket is **protected** (`VpnService.protect()`) so it goes outside the VPN tunnel.
   - A `TcpSession` is created to store state (IPs, ports, sequence numbers).
   - A **SYN‑ACK** packet is crafted and sent back to the client via the TUN interface.
   - A `SocketReader` thread starts to push data from the remote server back to the client.
4. Data packets from the client are forwarded directly to the remote socket.
5. Data from the remote server is wrapped in IP/TCP headers (with correct ACKs) and written to the TUN.
6. FIN/RST packets close the session and clean up.

This approach essentially makes the VPN a **transparent TCP proxy** – but without a full TCP stack, it relies on the client’s stack to handle retransmissions, window scaling, etc.

---

## Known Issues & Limitations

- **No TCP stack implementation** – the app just mimics basic handshakes and data forwarding. Complex scenarios (out‑of‑order packets, window scaling, selective ACK) will break.
- **Thread safety holes** – although some fixes were applied (e.g., synchronized `TunWriter`), race conditions still exist.
- **VPN restart loops** – the service used `START_STICKY` which caused infinite crash loops; now it uses `START_NOT_STICKY` but may still misbehave.
- **Sequence number management** – only a simplistic increment is used; retransmitted data will confuse the session.
- **No IP fragmentation handling** – packets larger than MTU are not reassembled.
- **No UDP/ICMP support** – only TCP is processed.
- **May leak connections** – if the app is killed abruptly, remote sockets may stay open.
- **VPN permission revocation** – if the user revokes the VPN, `establish()` returns `null` and the service stops.

---

## Building

1. Clone the repository.
2. Open the project in **Android Studio** (Arctic Fox or newer recommended).
3. Build and run on a device/emulator (API 21+).

No special configuration is required.

---

## Usage

1. Launch the app.
2. Tap **Start**.
3. Grant VPN permission when prompted.
4. All TCP traffic from the device will now be routed through the proxy.
5. Tap **Stop** to shut down the VPN and close all connections.

> You can monitor logcat with the tag `BJP` or `PacketProcessor` to see what’s happening.

---

## Disclaimer

This software is provided **“as is”**, without warranty of any kind. It is intended for **educational purposes only**. Do not use it to circumvent network policies or for any illegal activity. The authors are not responsible for any misuse or damage caused by this program.

---

## Credits

- Inspired by [GoodbyeDPI](https://github.com/ValdikSS/GoodbyeDPI) and various transparent proxy implementations on Android.
- Built with `VpnService` and raw socket programming (the hard way).

---

## License

I got no license.