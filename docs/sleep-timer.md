# Sleep Timer

The moon button of the player stops the music once nobody has used the phone for a time that you
choose, from 5 to 90 minutes. Then the timer turns itself off.

## What counts as using the phone

| What happens | What the timer does |
| --- | --- |
| The phone is unlocked and its screen is on, whatever app is open | Stands still, at the full time |
| The screen goes off, or the phone is locked | Starts from the full time |
| You play, pause, skip or press another button for the music, on the lock screen, headphones or a watch | Starts over |
| You change the volume while music plays | Starts over |
| A notification lights up the lock screen, or you look at it without unlocking | Goes on |
| The always-on display or a screen saver is showing | Goes on |
| A call or another app interrupts the music | Goes on, and the music doesn't resume after the time is up |
| You pause the music | Waits, and starts from the full time when you play again |

While the timer is on, lyrics and the visualizer don't keep the screen on, whatever the settings say,
because the time would never run out. Another app that keeps the screen on, such as a video, still does
that.

If the phone has no lock screen at all, anything that turns its screen on counts as using it.

## What it does to your statistics

The songs that began after you last used the phone are marked as slept through once the timer stops the
music. The one that was playing at that moment still counts. Marked songs stay in the history, but the
statistics, the wrapped, the most played songs and the forgotten favorites leave them out. **Settings →
Listening History → Count songs you slept through** brings them back, also those from the past.

Nothing is marked if you wake up and use the phone before the time is up.

## For developers

`ObelusApp.sleepTimer` holds the chosen time, or null while the timer is off. It isn't stored, and ends
with the playback service. [`SleepTimer`](../app/src/main/kotlin/io/github/ladysharkyshark/obelus/playback/SleepTimer.kt)
does the work in that service, and listens to these:

- `PowerManager.isInteractive`, with the broadcasts `ACTION_SCREEN_ON` and `ACTION_SCREEN_OFF`. Despite
  their names, they tell whether the phone is awake, so the always-on display counts as off. A screen
  saver counts as awake, which is why there are `ACTION_DREAMING_STARTED` and `ACTION_DREAMING_STOPPED`.
- `KeyguardManager.isKeyguardLocked`, which is true for any lock screen, also one without a PIN, and
  `ACTION_USER_PRESENT`, which is sent when it is gone. That comes from the System UI app instead of Android
  itself, so only an exported receiver gets it.
- `onPlayerInteractionFinished` of the media session, for whatever controls the music. Interruptions use
  the player directly, so they don't count.

The mark is the column `asleep` of the table `Play`.
