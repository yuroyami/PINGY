# Pingy

Open work lives in GitHub issues. Rules for changes are in `CONTRIBUTING.md`.

## Gotchas

- Kotlin/Native invalidates a map entry reference as soon as the map changes, so copy the key and value out before any `remove` (#25).
- With glibc, `-std=c11` hides `getaddrinfo` and `struct addrinfo`, and a Mac never shows it. Compile the C tests as `-std=gnu11` and run the Linux header check (#31).
- Only Linux rewrites the ICMP identifier. Apple kernels send the value the core writes (#5).
- `CLOCK_MONOTONIC` stops during sleep on Linux and Android but not on Apple. The JVM's `System.nanoTime()` stops during sleep on macOS and Linux (#11, #12).
- A host firewall that filters new binaries (LuLu, for example) makes a blocked ICMP socket fail `send()` with EPIPE. For live experiments, load the core as a shared library from `python3` through ctypes (#5).
- Run one `./gradlew :desktopApp:run` at a time, and find its JVM with `jps -l | grep desktop.MainKt`, not with `pgrep -f` (#12).
- GitHub's hosted runners drop outbound ICMP, and Linux jobs must widen `net.ipv4.ping_group_range` before the first Gradle step (#31).
- A changed dependency needs `gradle/verification-metadata.xml` regenerated, or the build stops (f0f5ae0).
