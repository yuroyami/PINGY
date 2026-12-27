# Releasing Pingy

CI cannot hold a phone, sign with a Developer ID or wait ten minutes on a real network. Run this checklist for each release. Write one line per check in the release notes: passed, failed, or not done with the reason. Fix a failed check before the release.

## Before you start

1. Follow the steps under [App version](CONTRIBUTING.md#app-version).
2. Check that CI is green on the release commit.

## Android, on a physical phone

Write down the model, the Android version and the ABI.

1. Install the last release and add two targets. Then install the new version over it. Both targets are still there, and a paused one is still paused.
2. Add `127.0.0.1` and `1.1.1.1`. Both reply within 5 seconds.
3. Move from Wi-Fi to mobile data. The panels go on within a few seconds, with no long stretch of loss.
4. Turn airplane mode on for 10 seconds. The graph shows a message. Turn it off, and the panels recover without a restart.
5. Rotate the phone and change the system theme. The graphs show no gap.
6. Press Home, wait 30 seconds and open the app again. Every panel pings again.
7. Turn on TalkBack. It reads the host, the latest result and the counts, and it does not read them again on its own.
8. Start the app on a phone in light mode. There is no white flash.

## iOS, on a physical iPhone

1. Add the address of the router and choose "Don't Allow" for the local network. The graph shows a message. Allow it in Settings, and replies arrive.
2. Do steps 3 to 6 of the Android list.
3. Turn on VoiceOver. It reads the summary of the panel.
4. On a Mac, share the internet over a NAT64 network (hold Option in the Internet Sharing settings). `one.one.one.one` replies.

## Desktop

1. Close the window right after you add a target. Open the app again, and the target is there.
2. On macOS, Cmd+Q quits the app and Ctrl+Q does not.
3. Put the machine to sleep for one minute. LOSS does not rise.
4. Signed macOS download, only when the release has one: follow the steps under [Desktop](CONTRIBUTING.md#desktop). `spctl --assess` prints `accepted`. A download from a browser opens with no warning. Without a signature, write "macOS: not notarized".

## Long run

Ping `1.1.1.1` for 10 minutes with the screen on. At the same time, run `ping -i 1 -c 600 1.1.1.1` on another device in the same network. The loss that Pingy shows is at most 1 percentage point above the loss that `ping` shows.

## Frame times

Run this on the same phone for each release, after 60 seconds with 24 panels:

```bash
adb shell dumpsys gfxinfo com.yuroyami.pingy
```

Write down the phone, the refresh rate and the 95th percentile. The release waits when the number is more than 20% above the last release.

## Publish

1. Tag the commit and publish the GitHub release. The release workflow builds the packages.
2. Name every machine that nobody checked, such as an Intel Mac or a 32-bit ARM phone.
