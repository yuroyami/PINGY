# Pingy

Open work lives in GitHub issues. Rules for changes are in `CONTRIBUTING.md`.

The build uses the Kotlin Toolchain (`./kotlin`, `project.yaml`, `module.yaml`). There is no Gradle build. The local build plugins are in `build-plugins/`, and CONTRIBUTING.md lists the commands.

## Gotchas

- Kotlin/Native invalidates a map entry reference as soon as the map changes, so copy the key and value out before any `remove`.
- With glibc, `-std=c11` hides `getaddrinfo` and `struct addrinfo`, and a Mac never shows it. Compile the C tests as `-std=gnu11` and run the Linux header check (#31).
- Only Linux rewrites the ICMP identifier. Apple kernels send the value the core writes (#5).
- `CLOCK_MONOTONIC` stops during sleep on Linux and Android but not on Apple. The JVM's `System.nanoTime()` stops during sleep on macOS and Linux (#11, #12).
- A host firewall that filters new binaries (LuLu, for example) makes a blocked ICMP socket fail `send()` with EPIPE. For live experiments, load the core as a shared library from `python3` through ctypes (#5).
- `./kotlin run -m desktopApp` turns Compose Hot Reload on, and that draws every frame. Add `--no-compose-hot-reload` before you measure CPU.
- Run one `./kotlin run -m desktopApp` at a time, and find its JVM with `jps -l | grep desktop.MainKt`, not with `pgrep -f` (#12).
- GitHub's hosted runners drop outbound ICMP, and Linux jobs must widen `net.ipv4.ping_group_range` before the first `./kotlin` step (#31).
- A changed dependency needs `python3 scripts/verify_dependencies.py --write`, or the dependency check fails.
- `shared/composeResources/files/legal/` holds copies of the root legal texts. Edit the root files, then run `./kotlin do syncLegalTexts`.
- The app version lives in `app-identity.module-template.yaml`, which KiteConfig reads. After a change, follow the steps under "App version" in CONTRIBUTING.md. KiteConfig does not set `versionName` and `versionCode` in `androidApp/module.yaml`, so they change by hand.
- The `.def` files and `icmp_core.h` live in `shared/cinterop@ios/`. The toolchain ignores a plain `cinterop/` folder, because `shared` also builds Android and the JVM.
