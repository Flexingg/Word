# Android reading goals and study tools

## Read before apps

Open Settings → Read before apps. Choose minutes or chapters, enter a daily target, select one or more apps and tap Agree & set up. Enable Word reading goal in Android Accessibility settings. Return to Today to see the current count. To stop, use Turn off in Word or disable the service in Android.

Word uses the reader’s active time and distinct completed chapters. Listening is separate. The same chapter counts once a day. Progress follows the device’s local date. The count can take a few seconds to update as reading sessions are saved.

This is a voluntary focus aid. Android starts the selected app first. Word reacts to a window change by returning Home, so the app can appear briefly. It does not suspend packages, stop notifications, or close background tasks. Apps remain usable when the service is disconnected or fresh progress is unavailable. System apps, Word itself, launchers, the default phone and SMS apps and the current keyboard are excluded.

The service filters window events to selected package names. It never requests a window hierarchy, text, screenshots, gesture injection or key logging. The app selection stays in private preferences on this device. There is no Shizuku dependency. For Play distribution, complete the AccessibilityService declaration, include the consent and feature walkthrough and review the store disclosure before submitting. Word is not designated as an accessibility tool.

## Study tools

- Hold a bottom tab for shortcuts, help and hidden destinations. Use Settings → Customize navigation to reorder or hide tabs.
- Search supports quoted phrases, uppercase OR between unquoted alternatives, and Strong’s codes. Save a term by tapping Save search. Tap Saved again to remove it. Search history and recent passages have separate clear actions.
- Use the menu on a memory verse to assign a local collection. Practice list and Most missed do not alter schedules. In scheduled review, use Initials or Type, snooze for an hour or undo the latest grade. Weekly recall counts all ratings except Again as remembered.
- In Progress, choose a period and open Books and timeline. Reading and listening totals use active session time. Book and chapter breakdowns attribute each session to its starting passage. Export shares aggregate text, without note bodies.
- Settings → Downloads and offline storage links to audio downloads and the Library. Retry only requeues failed or stopped chapters.
- Settings → Export and backup offers optional daily recovery copies of the existing Word backup. The three newest copies remain in app-private storage. They may retain previously deleted material. Switch off the schedule to delete them. Export to another location before uninstalling. Device-only controls such as the app list and navigation preferences are separate.
- Add Word study shortcuts from the Android widget picker for Search, Memory and Progress.

## Device checks before release

1. With the service off, confirm that selected and unselected apps open normally. Decline setup once and repeat after accepting.
2. Select a nonessential app, choose one minute, launch it from Home and Recents and verify the return to Home. Check that Settings, phone, launcher and Word remain available.
3. Listen for a minute, then read actively for a minute. Only reading should unlock the selection. Check the Today count and launch the selected app.
4. Repeat with two chapters. Confirm repeated reading of one chapter does not count twice. Check local midnight, reboot and disabling the service.
5. Test at large font sizes and with TalkBack. Verify that the navigation tabs announce selection and offer a long-press action.
6. Test backup preview, merge and replacement on disposable data. Verify recovery after an interrupted backup and confirm that turning off the schedule permits removal of all copies.
