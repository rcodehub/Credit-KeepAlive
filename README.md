# Credit-KeepAlive

Keeps a family's credit cards in use so banks don't close them for inactivity. Cards are grouped by owner,
and each person gets a reminder on their own phone or by email when a card is due.

**Beta.** Under active development and updated often.

Created entirely by AI (Claude). Tested, but not in every situation. Do your own due diligence before
exposing it to the internet.

## Install on Unraid

Credit-KeepAlive is in Unraid's Community Applications:

1. Open the Apps tab and search for Credit-KeepAlive.
2. Click Install, check the ports (web `8686`, phone `2586`), and Apply.
3. Open `http://<server-ip>:8686`.

To install from this repository instead, copy `unraid/my-Credit-Keepalive.xml` to `/boot/config/plugins/dockerMan/templates-user/` on your server. Then open the Docker tab, click **Add Container**, choose Credit-KeepAlive from the template list, and Apply.

| Setting | Required? | What to enter |
|---|---|---|
| Login password | No | Leave blank to choose it on your first visit |
| Time zone | No | Defaults to `America/New_York` |
| Behind a reverse proxy (`TRUST_PROXY`) | No | Leave blank unless a reverse proxy or Cloudflare Tunnel is in front of the app |

Keep the default ports (`8686` web, `2586` phone) and app data folder unless you need to change them.
Your data lives in `/mnt/user/appdata/credit-keepalive` (`cards.db` and `card-images`). Back up that folder.

**First run:** open `http://YOUR-SERVER-IP:8686`, set a password if you didn't in the template, then open
**Settings**. The phone address and the app's web address are filled in from the address you opened, so there's
nothing to enter for a home network. Check that **Phone server status** says **ready**.

**Behind Cloudflare Tunnel or Nginx Proxy Manager:** in **Settings → Phone server address**, enter your
hostname with `https://` and **no port**, such as `https://ntfy.example.com`. The proxy handles the port, so
don't add `:2586`. Point that hostname at port `2586`, and point your app hostname at port `8686`. Turn on
WebSocket support and set `TRUST_PROXY` to `1` in the template.

## Set up your phone

With a reverse proxy (Cloudflare Tunnel or Nginx Proxy Manager), give the phone server and the web app their own hostnames. For example, `ntfy.example.com` sends to port 2586 for the phone, and `keepalive.example.com` sends to port 8686 for the web app and the Mark Used buttons. One hostname can't serve both, because the phone server would answer the Mark Used requests with a 404. Set both addresses in Settings → Address, then press Check Web Address.


Settings has these four steps with your own addresses and passwords filled in.

1. Install the free **ntfy** app.
2. In the app, add a user for the server: the **phone server address**, username `phone`, and the password shown in **Settings**.
3. Choose **One household topic** (every phone gets every reminder) or **Own topic per person** (each person's reminders go only to their own topic). You can switch at any time.
4. Subscribe to the topic: tap **+**, choose that server, and enter the household topic, or the person's own topic from **People → Alerts**.

Test it with **Settings → Send test to default alerts**. "Test sent" means the phone server accepted the
message. If nothing arrives within a minute, check the phone is logged in and subscribed to the topic.
Away from home, the phone needs a VPN such as Tailscale to reach the server.

The phone server requires a login for everything. The container creates three logins on each start:
`phone` (for phones, read-only), `admin` (for the ntfy web page) and `publisher` (used by the app).
**Settings** shows the `phone` and `admin` passwords and can make new ones. After a new phone password,
log in again on each phone.

## Using the app

- **Cards** show the issuer, last 4 digits, owner and progress through the current cycle. Add a card from the dropdowns.
- **Mark used today** resets the clock. **Other date** back-dates it. **Use next** shows the most urgent card.
- **Card pictures** are optional (PNG, JPG, GIF or WEBP, up to 4 MB). Each card uses a generated picture until you add one.
- **People** controls each person's reminders. Turn them off without deleting anyone.
- **History** lists every logged use. Undo removes an entry.
- **Reminders** go out once a day at the hour set in Settings. Overdue cards repeat.
- **Import** cards from the Excel template (Settings → Card settings → Import, or the Import button) or a CSV with the columns `Issuer,Card,Last4,Owner`. You review everything before it's saved.
  Full card numbers are rejected.
- **Email** works through Apprise. Add an address in Settings, for example
  `mailto://yourname:app-password@gmail.com?to=you@example.com`.
- **Card settings**: default days between uses, spreading of due dates, card pictures, and the issuer and card lists. Find Card Names reads an issuer's card list page and lists the card names it finds for you to tick.
- **Default days between uses** applies to every card without Fixed due date. Saving Card Settings sets those cards to the number you enter, including cards with their own number.
- **Spreading due dates** (Card Settings, or Spread Due Dates Now) sets each card without Fixed due date to the default days, then gives it a random due date within its window. The window runs from up to the spread percentage early to the cycle end. Days are picked to avoid days that already have cards due, but only among cards of the same owner, because each person's credit use is individual. Set the percentage to 0 to always use the cycle end. Overdue cards are due today.
- **Fixed due date** (Edit Card) keeps a card on its cycle end and on its own number of days. Spreading and the default never move it.
- **Auto-charge** (Edit Card) marks a card whose recurring charge counts as its use. It gets no reminders and no due date, and takes no day from other cards. Instead it gets a check-in reminder every few months (Settings, default 3) asking you to confirm the charge still runs, and to switch Auto-charge off if it has stopped.
- **Overview** (top menu) lists every card by owner, with when it comes up and how its due date is spread. It is read-only.
- **Send Test Due Card** (Settings → Tests) sends a fake reminder with a Mark Used button. Press it on your phone or follow the email link, then Check Test Result shows that the button reached the app. No card is changed.
- **Backup and restore** (Settings): Download backup saves every card, setting, card picture and the phone server's logins to one zip. Restore replaces everything from a backup zip. The zip holds logins and secrets, so store it privately. Restart the phone server after a restore.
- **Theme**: the Theme button in the top bar sets the colour theme, light or dark, corner rounding, font, shadows and page width.

## Opening it to the internet

- Use a reverse proxy or tunnel with https. Don't forward port 8686 or 2586 on your router.
- Set `TRUST_PROXY` to `1`, so a stranger's wrong passwords lock out the stranger and not you.
- Use a long password. For more protection, put a login page such as Cloudflare Access in front, and let only `/api/v1/` and `/used/` through it.
- If every phone uses the Android app, there's no need to publish port 2586 at all.

## iPhone web app

An iPhone can use Credit-KeepAlive like an app, with reminders and without ntfy. It needs iOS 16.4 or later and an https address for the web app.

1. In Safari on the iPhone, open your https address and log in.
2. Tap **Share**, then **Add to Home Screen**.
3. Open **KeepAlive** from the Home Screen and log in once more. The Home Screen app keeps its own login.
4. Go to **Phones**, choose whose reminders to show, and press **Turn On Reminders**. Then press **Send Test**.

Tapping a reminder opens the card with a Mark Used button. iPhone web apps can't have buttons on the reminder itself.
Reminders travel through Apple's push service, encrypted so that only the phone can read them. The container needs to reach `web.push.apple.com`. If a reminder can't be sent, ntfy is used instead.
Repeat these steps on each iPhone. Other browsers that support web push work the same way.

## Android app

**[Download Credit-KeepAlive.apk](https://github.com/rcodehub/credit-keepalive/releases/latest/download/Credit-KeepAlive.apk)** (the newest version)

The app is an alternative to ntfy for Android phones (Android 8 or later). It shows every card, marks cards as used, and shows its own reminders.

1. Download the app on the phone, from the link above or from your own server's dashboard, and open it to install. Android asks you to allow installs from the app you opened it with.
2. On the web, open **Phones**, check the home and public addresses, and press **Create Pairing Code**.
3. In the app, tap **Scan Code**.

The app tries the home address first, then the public one. The public address must use https. Uses marked without a connection are kept on the phone and sent later. The app checks for reminders about every 15 minutes, and Android may delay that while the phone sleeps. **Allow Background Checks** in the app's Settings helps.

**Tailscale** works too, by the 100.x address, the device name or an https name ending in .ts.net. Add it to one phone with **Change Address** in the app: it is kept next to the home and public addresses. An iPhone needs the https one.

If the address changes while a phone is away from home, use **Change Address** in the app. For all phones, use **Phones → Save Addresses** on the web.

If the public address is behind a login page such as Cloudflare Access, let `/api/v1/` through it. Each phone has its own key, and removing the phone on the Phones page ends its access at once.

The container carries the app version that belongs with it. After you update the container, the app offers the update within about 15 minutes, or at once when you open it. The download opens in the phone's browser, and you install it from there.

The source and build steps are in [android](android/README.md).

## Security

- Keep the app on your home network, or behind a reverse proxy with HTTPS.
- Five wrong passwords from one address lock the login for five minutes.
- Mark used links in notifications work without a login. Each carries a secret token and can only mark a card as used.
- Every published image is scanned with Trivy. Findings with a fix available are listed under the repository's Security tab (Code scanning). The scan only reports and never stops a publish.
- Only the last 4 digits of each card are stored. Alert addresses and passwords are stored in `cards.db`,
  so protect the appdata folder.

## Run without Unraid

Put the files from this repository in one folder, then run:

    docker compose up -d --build
