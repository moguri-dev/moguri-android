# Notifications without a permanent notification

Up to 0.3.0 the app ran a foreground service that held a WebSocket to each computer and showed an ongoing "Moguri notifications" entry for it. That entry is gone. This page says what replaced it, what you can expect from it, and which Android rules decide that.

## The constraint

- The phone talks only to your own computer, over your tailnet. There is no push server and no Firebase Cloud Messaging, so nothing outside the phone can wake the app.
- Android lets an app keep working in the background only inside something the system knows about. A foreground service is the one that may hold a connection for hours, and every foreground service type must show a notification for as long as it runs. The foreground services overview says that work not worth a visible notification should use another kind of background work.
- Since Android 15, a network request outside such a "valid process lifecycle" fails, so a socket that is simply left open after the app leaves the screen is not an option either.

So near-real-time delivery while the app is closed is not possible without the permanent notification. What is left is: real time while the app is on screen, and scheduled checks otherwise.

## The design

`NotificationSync` (owned by `MoguriApp`, the application class) decides between two modes:

**On screen.** While any screen of the app is started, it holds one `GatewayConnection` per computer that has notifications on. Notifications arrive at once. A broken connection retries by itself with a growing delay, and at once when the default network changes.

**Off screen.** When the last screen stops, it closes the connections and schedules checks with `BackgroundChecks`:

1. An inexact alarm that may fire while the phone is idle (`AlarmManager.setAndAllowWhileIdle`). The first three come 1, 2 and 5 minutes apart, because a session often ends shortly after you put the phone away. After that there is one every 10 minutes. Each alarm sets the next one before anything else.
2. The alarm starts a `JobScheduler` job that needs a network. On Android 12 and newer it is an expedited job, which Android starts quickly and which may use the network during Doze and battery saver. When the app has used up its expedited allowance, and on Android 11, it is an ordinary job.
3. A second, periodic job (every 15 minutes, kept across restarts) fills in whenever no check ran in the last 10 minutes, and sets the alarm again when it is missing.

**A check** (`CheckJobService`) opens a connection to each computer, sends the stored position, shows what the computer replays, and closes. It ends when every computer answered or after 10 seconds. The gateway replays at most 50 notifications, none older than a day, and tells the phone which ones were answered or read elsewhere so they disappear.

The checks use the phone's default network on purpose, not the network object the job is given: only the default network goes through the Tailscale VPN.

`BootReceiver` schedules everything again after a restart of the phone and after an update of the app. Android also delivers that broadcast the first time the app is opened after a force stop.

## What you get

| Situation | Delivery |
| --- | --- |
| App on screen | At once. |
| App closed or in the background, phone in use | Typically within 10 to 15 minutes, sooner in the first minutes after leaving the app. |
| Phone idle for a long time (Doze) | At best about every 10 to 15 minutes while Android grants expedited jobs, otherwise at Doze's maintenance windows, which grow apart to an hour or more. |
| Battery saver | Checks are held back; expect late delivery. |
| App not opened for days | Android moves the app to a lower standby bucket and allows fewer alarms and jobs, down to about one job a day and no network in the lowest ones. |
| Force stopped, or background use restricted in Android settings | Nothing until you open the app. |
| Phone not on the tailnet, or computer asleep or off | The check finds nobody. The next one tries again. Notifications older than a day are not replayed. |

These are not guarantees, and the app cannot give any: Android chooses when an inexact alarm fires and when a job runs. What the app does guarantee is that nothing within the gateway's replay limits is skipped or shown twice, because it stores its position per computer and only moves it forward once the computer said the phone is caught up.

Android documents the limits this relies on:

- [Foreground services](https://developer.android.com/develop/background-work/services/fgs): every one shows a notification.
- [Schedule alarms](https://developer.android.com/develop/background-work/services/alarms/schedule): inexact alarms never fire early and, on Android 12 and newer, fire within an hour of the requested time unless a battery restriction applies; alarms are dropped at shutdown.
- [Optimize for Doze and App Standby](https://developer.android.com/training/monitoring-device-state/doze-standby): Doze suspends network access and defers jobs and standard alarms; an app gets at most one allow-while-idle alarm per nine minutes.
- [App Standby Buckets](https://developer.android.com/topic/performance/appstandby) and [power management restrictions](https://developer.android.com/topic/performance/power/power-details): how many alarms, jobs and expedited jobs each bucket allows.
- [`JobInfo.Builder.setExpedited`](https://developer.android.com/reference/android/app/job/JobInfo.Builder#setExpedited(boolean)): expedited jobs and their allowance.
- [Android 15 behavior changes](https://developer.android.com/about/versions/15/behavior-changes-all): network access outside a valid process lifecycle, and what a force stop cancels.

## What was considered and left out

- **Keeping the foreground service with a quieter notification.** Still a permanent notification; hiding its channel is the user's choice, not something the app can do.
- **Exact alarms.** `SCHEDULE_EXACT_ALARM` is a special permission the user has to grant in settings, `USE_EXACT_ALARM` is meant for alarm clocks and calendars, and Doze limits both to the same one per nine minutes anyway.
- **Asking to be exempt from battery optimization and running a plain background service.** The exemption allows network and wake locks in Doze but is not a documented way to keep a service alive, and Android may stop the process at any time.
- **A push service.** It would need a server that knows about your sessions, which is what this app avoids.
- **WorkManager.** It runs on JobScheduler on every Android version this app supports. The app uses JobScheduler directly for its jobs and so adds no dependency.

## Other notifications

- **A computer refuses the phone** (the gateway closes the connection with code 1008: the device was unpaired or revoked, or the stored protocol version no longer matches). A background check posts one ordinary, dismissible notification in the "Connection problems" channel. It is not repeated until that computer accepted the phone again or its notifications were turned on anew. On screen there is no such notification: the client itself reconnects or shows the problem.
- **App updates** have the channel "App updates". A periodic job (every 12 hours, on an unmetered network, with enough battery, kept across restarts) downloads and verifies a newer release and posts one dismissible notification per version, unless the app is on screen, where a dialog offers it. Tapping it opens About and starts the install. The job is not scheduled when automatic updates are off, when Obtainium installed the app, or in development builds.

## Stored on the phone

In the app's private preferences, which are not backed up: per computer the device token, profile and protocol version the client handed over, the position of the last handled event, the time and result of the last contact, and whether the refusal notification was shown; plus the time of the last check. Turning notifications off or removing the computer deletes that computer's entries.

## Upgrading from 0.3.0 or older

Installing the update stops the old process and its foreground service, and the service no longer exists in the new version. On its first start the new version deletes the "Connection" notification channel (which also removes the old entry), cancels the old service's retry alarm, and schedules the checks. The "Sessions" channel keeps its ID, so your sound and visibility settings for it stay. The permissions `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE` and `WAKE_LOCK` are no longer requested.
