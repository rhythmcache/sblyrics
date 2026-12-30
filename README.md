# sblyrics

An LSPosed module that injects scrolling text into the start side of the `com.android.systemui` status bar.

Currently, it displays scrolling song lyrics when music is playing.

Tested on Android 17. Still under active development, so expect bugs and incomplete features.

## Preview

![Status bar lyrics demo](media/demo.gif)

<img src="media/ui.png" alt="SB Lyrics settings UI" width="320" />

## Installation

1. Install the APK.
2. Enable **SBLyrics** in LSPosed and set its scope to **System UI**.
3. Restart SystemUI.

## Testing

You can manually set or hide the scrolling text using ADB or a root shell.

Show scrolling text (and hide the clock):

```bash
su -c 'am broadcast -a io.github.rhythmcache.sblyrics.SET -p com.android.systemui --es text "a deliberately long lyric line"'
```

Hide the text (the clock comes back):

```bash
su -c 'am broadcast -a io.github.rhythmcache.sblyrics.SET -p com.android.systemui'
```
