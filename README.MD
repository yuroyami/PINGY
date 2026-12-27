# Pingy

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="art/readme/hero-dark.svg">
    <img src="art/readme/hero-light.svg" width="960" alt="Pingy: live ping graphs for all your hosts. A live graph of the host 1.1.1.1, where each reply is a bar and its color shows how slow it was.">
  </picture>
</p>

An app that pings your hosts and draws every reply as a bar in a live graph. Type `1.1.1.1`, `google.com`, your router or a game server, and it starts.

> [!NOTE]
> Pingy is not on the App Store or Google Play yet, and there is no ready build of this version. To try it, [build it yourself](#build-it).

## Read the graph

- **A taller bar** is a slower reply.
- **The color** shows the speed too. It changes while the bar waits, and stops when the reply arrives.
- **A red mark** at the bottom is a lost ping. A ping counts as lost after 3 seconds.

Hold the graph to stop it and read single pings.

## What it does

- Up to 24 hosts at the same time, each with its own graph.
- Average, jitter, loss and range, always on screen.
- Sliders for the packet size, the time window and the graph height. They work at once, without a restart.
- It follows your device from Wi-Fi to mobile data.
- When your own device has no network, it says so and does not count that as packet loss.

## Platforms

| Platform | Needs |
|---|---|
| Android | 8.0 or newer |
| iOS | 15.0 or newer |
| Desktop | macOS or Linux. Windows does not let a normal app send pings this way |

## Privacy

Pingy has no ads, no account, no analytics and no crash reporter. It sends pings to the hosts that you add, and looks up the address when you type a name. Nothing else leaves your device. The [privacy policy](PRIVACY_POLICY.md) has the details.

## Build it

Pingy is written in Kotlin with Compose Multiplatform. The `./kotlin` script downloads the build tools on first use. The desktop app also needs a C compiler. To start it:

```bash
./kotlin run -m desktopApp
```

[CONTRIBUTING.md](CONTRIBUTING.md#building) covers Android, iOS, the installers and the tests.

## Feedback

[Open an issue](https://github.com/yuroyami/PINGY/issues/new) to report a bug or ask a question.

## License

[AGPL-3.0](LICENSE)
