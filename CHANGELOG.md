# Changelog

Newest day first. Within a day, the latest change is listed first.

## Overview

What Credit-KeepAlive can do now, grouped by area. The daily entries below have the detail.

- **Cards and due dates:** Each card has a number of days between uses. Spreading sets every card without Fixed due date to the default number, then gives it a random due date in its window. The window runs up to the spread percentage early to the cycle end. Spreading is done per owner, so each person's schedule is independent. Fixed due date keeps a card on its own days and cycle end. Mark used re-plans the card. Card Settings explains the spread percentage. An Overview page shows every card by owner, with its next due date, window and spread.
- **Cards and pictures:** Import cards from an Excel (.xlsx) or CSV file with dropdowns. Find Card Names reads an issuer's site for card names. Find Pictures reads an issuer's page (up to 12 MB) for card pictures, with progress and a choice of matches. Pictures are served through this server.
- **Phone apps:** An Android app and an iPhone Home Screen web app show cards, mark them used and give their own reminders. The Phones page sets them up. Each person can use an app, ntfy or both.
- **Phones and email:** Phone and web addresses are found automatically and can be changed in Settings, with warnings for common mistakes and a Check Web Address button. Choose one household topic or one per person. Phone logins can use your own passwords. Settings has four numbered steps for each phone. Email works through Apprise.
- **Testing:** Send Test Due Card sends a fake reminder with a Mark Used button, and shows on Settings and the test page whether the button reached the app. Test messages check that the phone server stored them.
- **Backup and restore:** One zip holds every card, setting, picture and phone login. Restore checks the zip before changing anything.
- **Settings and look:** Settings has sections for reminders, phone alerts, email alerts, login and tests. Card Settings holds due dates, pictures, issuers and cards. A Theme menu sets 10 colour themes, light or dark, corner rounding, font, shadows and page width, with a live preview. Headings use Proper Case.
- **Security:** CSRF protection on every form, security headers, login lockout per address, a rate limit on Mark Used, a Secure cookie over HTTPS, no caching of pages with card details, and a password change signs out other browsers. Pictures from private network addresses are refused.
- **Reliability:** The phone server starts reliably on first run. Every page shows its version (date, run number and commit). deploy.bat copies the files it needs.

### 2026-12-28

- Tailscale: plain http addresses ending in .ts.net are accepted on the Phones page and in the app.
- Android app 1.2.2: updates download in the phone's browser, so the app no longer asks to install other apps. That permission is the likely cause of a Google Play Protect warning on 1.2.0.
- Marking a card used now also shows when it is due next.
- Choosing another day a card was used starts on today, not on the month it was last used.
- The Android app can be downloaded from the dashboard, and from every release on GitHub.
- Android app 1.2.0: tells you when a new version is ready and installs it from your own server. The Phones page also has a download link.
- ntfy 2.39.0, a security release. Each new image now picks up the newest ntfy by itself, and is published only after it starts and answers.

### 2026-12-27

- Fixed in the Android app (1.1.1): Used on Another Day was ignored when the day was earlier than the card's last use. The picked day now counts, and the due date follows it.

### 2026-12-23

- Android app: see, add, edit and mark cards as used from a phone, with its own reminders and a Mark Used button. It doesn't need ntfy. Pair a phone on the new Phones page. Save Addresses there updates phones that are already paired, and Change Address in the app covers a phone that can't reach the old one.
- Messages such as "Saved" stay at the bottom of the window until closed, so they can't be scrolled out of view.
- iPhone web app: add Credit-KeepAlive to the Home Screen and it opens like an app and shows reminders without ntfy. Set it up on the Phones page. Needs an https address and iOS 16.4 or later.
- Phone-sized screens: a smaller header that scrolls away, and no zooming in when you tap a box.
- Choose ntfy, the phone app or both for each person. If a phone stops checking in for 3 days, its reminders go back to ntfy.
- Safer to open to the internet:
  - Password lockouts can't be dodged with faked or changing addresses, and guesses spread over many addresses are paused. The home network and paired phones aren't affected.
  - Strangers can't send large uploads or hold connections open to freeze the app.
  - The first password can only be set from the home network. New passwords need 12 characters.
  - The login cookie is https-only when opened over https, and shared caches are told not to keep card pictures.
  - With TRUST_PROXY on, the phone server also counts each visitor separately.
- Fixed: Fixed due date was ignored when ticked while adding a card. It only worked from Edit Card.

### 2026-12-21

- Fixed a start-up failure after reinstalling from the template with existing data: ntfy refused to start with "if upstream-base-url is set, base-url must also be set". The phone address is now read from Settings at start-up, and instant iPhone push is only turned on when an address is known.
- Smaller image with fewer known vulnerabilities: pip is removed from the image after the install, the Python packages are at their latest releases, and the phone server (ntfy) is pinned to v2.38.4.
- Each published image is scanned with Trivy. Findings (medium and up, fix available) are listed under Security, Code scanning, and in the run summary. The scan only reports.

### 2026-12-19

- Auto-charge (per card, Edit Card): tick it when a recurring charge on the card counts as its use. Auto-charge cards get no reminders, no due date, and take no day from other cards. They still show on the dashboard and Overview, labelled as auto-charge. Mark Used still works.
- Auto-charge check-ins: every auto-charge card sends a check-in reminder every few months (Settings, Reminders: Check auto-charge cards every, default 3 months, 1 to 24). The reminder asks you to confirm the charge is still running and to turn Auto-charge off if it has stopped. It has no Mark Used button and is sent even when nothing else is due. Overview shows the next check-in.
- Saving a form (card, Settings, Card Settings) returns to the same place on the page instead of the top.

### 2026-11-27

- Last used date: enter the day a card was last used when adding or editing it. The next due date is worked out from that day. Leave it blank for a card never used. Future dates are refused. Entering a date does not add an entry to the usage history.

### 2026-11-26

- Spread Due Dates Now and saving Card Settings now set every card without Fixed due date to the default days, then spread the due dates. Before, spreading moved dates only, so a card set to 1 day stayed at 1 day. Fixed due date cards keep their own days.
- Default days between uses: a card set to its own number (for example 1 day) now changes when the default changes, unless Fixed due date is ticked on that card.
- Due dates are spread per owner. Each person's cards are spread only among that person's own cards, so one owner's schedule no longer affects another's. Owner names match regardless of capital letters or extra spaces.
- Spread due dates: every card with spreading on now gets a random day in its window, favouring the least busy days. Before, the choice was deterministic and often landed on the cycle end. Only cards with Fixed due date stay on their cycle end. Card intervals don't change this.
- Card Settings: the spread percentage now has a note that explains what it does, with the number of days early for the default cycle. Saving it re-plans every active card.
- Fixed due date (per card, Edit Card): tick it to keep the card on its cycle end, never on a random day. Spread Due Dates Now and saving settings leave these cards alone.
- Overview page (new, in the top menu): a read-only page of every card grouped by owner, with its last use, next due date, the days it can come up, and how it is spread.
- Send Test Due Card: Settings → Tests now shows whether the last test button press reached the app, so the result appears where the test was sent.
- Card Settings: saving the default days between uses now applies it. Saving sets every card without Fixed due date to the default number, including cards with their own number. Fixed due date cards keep their own number. Saving either setting plans every active card's due date again, so custom planned dates are reset. Changing the spread percentage on its own also takes effect now.
- Settings → Address: the phone address and the web address are labelled separately, with examples for a home-network address and for a separate proxy hostname each. Settings warns when both use the same host, or when the web address uses the phone port 2586. Check Web Address asks the server to reach the web address and confirms it is Credit-KeepAlive.
- Send Test Due Card (Settings → Tests): sends a fake due-card reminder with the same Mark used button, to the phone and email alerts. Check Test Result shows whether the button reached the app. The test changes no card, and its link expires after 30 minutes. Older test messages keep working until they expire, and the status page shows the button address to check from a phone's browser.
- Backup and restore (Settings): download one zip with every card, setting, card picture and the phone server's logins. Restore it on the same or a new server after confirming. The zip contains logins and secrets, so keep it private.
- Restore checks the zip first: only the expected files are accepted, paths that try to leave the data folder are refused, and the database must pass an integrity check. Nothing is changed if a check fails. Restart the phone server after a restore.
- Forms other than a backup restore are still capped at 6 MB.
- Theme preview: choosing a colour, font, shadow, width, corner rounding or light/dark in the Theme menu shows the change at once. Closing the menu without saving puts the saved look back.
- Find Card Names (Card Settings): reads an issuer's card list page and up to 12 card pages on the same site, then lists the card names for you to tick. Names already in the list are skipped.
- Picker thumbnails now load through this server. The page's image rules only allow this server, so the remote pictures were blocked before.
- Headings, navigation, buttons, table headers, menu options and page titles use Proper Case. Field labels, help text and messages stay in sentence case.
- Import: download an Excel template with dropdowns for the issuer, the card (listed for the chosen issuer) and the owner. Excel (.xlsx) and CSV files both import.
- Find pictures reads pages up to 12 MB. Larger pages are searched from the top, and you are told when only part was searched (it used to refuse pages over 3 MB).
- Find pictures shows a progress bar and elapsed time while it works.
- If the search finds no matching pictures, every picture on the page is listed so you can tick the ones you want and choose the card for each.
- Pictures from a page are refused if their address points to a private network.
- Settings page redesigned: sections for reminders, phone alerts (four numbered steps), email alerts, login and tests.
- New Card settings page: due dates, card pictures, and the issuer and card lists moved off Settings.
- Theme options moved to a Theme menu in the top bar, available on every page.
- Phone setup: the phone server address and the app's web address are found automatically and can be changed in Settings. The Unraid template no longer asks for them.
- Phone topics: choose one household topic for every phone, or an own topic per person. You can switch at any time in Settings.
- Settings shows four numbered steps for setting up each phone, with separate guidance for home networks and for Cloudflare Tunnel or Nginx Proxy Manager (https, no port).
- Phone logins can use your own passwords (8 to 64 characters), or a generated one.
- The phone server always sends the iPhone instant-push poll requests to ntfy.sh (the message content stays on your server).
- Security: changing the password signs out every other browser; pages with card details or passwords are no longer cached; the login redirect refuses backslash and control-character paths.
- Appearance settings: 10 colour themes, light, dark or follow device, corner rounding, font, shadows and page width. Saved in the database.
- Test messages now check that the phone server stored the message, and say what to check on the phone if nothing arrives.

### 2026-10-29

- Fixed first start: the ntfy server now starts, creates its auth file, then the logins are set up before it restarts. Earlier builds tried this too early and failed with "auth-file does not exist".
- Version number shown in the footer of every page, set at build time (date, run number and commit).
- deploy.bat now copies ntfy_accounts.py and fixes the template copy message.
- Phone server logins: admin, phone and publisher accounts. Anonymous access is off. Settings shows the phone and admin passwords and can make new ones.
- Unraid template: "Behind a reverse proxy" setting (TRUST_PROXY) added under advanced settings.
- Security: CSRF tokens on every form, security headers, login lockout per address (5 failures in 5 minutes), Mark used rate limit (10 bad tokens in 10 minutes), Secure cookie over HTTPS.
