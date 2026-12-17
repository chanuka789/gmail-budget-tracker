# Gmail budget tracker Android app plan

Plan date: 17 Dec 2026

A personal Android app, written in Kotlin, that reads your receipt emails from Gmail, sorts each purchase into a category, and shows where your money goes each month. Everything runs inside the app on your phone. There is no server, no Vercel and no Neon database. Code goes in your private GitHub repo **gmail-budget-tracker**.

Status: being built milestone by milestone (see section 13).

## 1. What the app does

- Signs in with your Google account and reads Gmail with read-only access. It can never send, delete or change your mail.
- Finds receipt and payment emails (card alerts, Uber, Talabat, Google Play, subscriptions and others).
- Pulls out the merchant, amount, currency, date and category from each one.
- Shows monthly totals, charts, budgets and a subscriptions list.
- Checks for new receipts automatically once a day, and again each time you open the app.

## 2. Architecture

| Part | Choice |
| --- | --- |
| Language | Kotlin |
| UI | Jetpack Compose with Material 3 |
| Structure | MVVM: screens, view models, repository, data sources |
| Local database | Room (SQLite on the phone) |
| Background work | WorkManager |
| Network | Retrofit or Ktor client, with kotlinx.serialization |
| Images | Coil, with a disk cache |
| Charts | Vico (a Compose chart library) |
| Secure storage | Android Keystore, through Tink, for the DeepSeek key |
| Dependency injection | Hilt |
| Minimum Android | Android 8.0 (API 26) |

Data flow: Gmail API → receipt reader (fixed rules first, then DeepSeek) → Room database → screens.

## 3. Google Cloud setup (one time, done by you)

1. Go to Google Cloud Console and create a project, for example “Budget Tracker”.
2. Open **APIs & Services → Library** and turn on the **Gmail API**.
3. Open **OAuth consent screen**. Choose **External**, fill in the app name and your email, and add the scope `gmail.readonly`.
4. Leave the app in **Testing** mode and add your own Gmail address as a **test user**. Only test users can sign in, so nobody else can use it.
5. Open **Credentials → Create credentials → OAuth client ID → Android**. Enter the app’s package name (for example `com.chanuka.budgettracker`) and the SHA-1 fingerprint of the signing key. You will need one client for the debug key and one for the release key.

This needs verification during the build: Google may ask you to sign in again about every 7 days while an app stays in Testing mode. If that happens, the app will show a “Sign in again” banner. Publishing the app for others would need Google’s security review, because `gmail.readonly` is a restricted scope. For personal use, Testing mode is enough.

## 4. Reading Gmail

- Sign-in uses Google Identity Services on Android, asking only for `gmail.readonly`.
- The app searches Gmail with queries such as receipts from known senders, and words like “receipt”, “invoice”, “payment”, “order” and “subscription”.
- It remembers the last message it read, so each check only fetches new mail.
- First run: it reads back a set period, for example the last 6 months, so the charts are not empty.

## 5. Turning emails into purchases

Two steps, cheapest first:

1. **Fixed readers** for your main senders, using simple text patterns:
   - Commercial Bank of Qatar card alerts
   - Uber
   - Talabat
   - Google Play
2. **DeepSeek fallback** for any other receipt. The app sends the email’s text (trimmed, with no attachments) to the DeepSeek API and asks for a JSON answer: merchant, amount, currency, date, category, and whether it is a subscription. DeepSeek’s API is OpenAI-compatible, so the call is a simple chat request with JSON output.

Rules:

- Each email is read only once, and the result is saved, so DeepSeek is not paid twice for the same email.
- If DeepSeek is unsure, the purchase is marked “Check” for you to confirm.
- Duplicates are removed, for example a card alert and a Talabat receipt for the same order.
- When you fix a category, the app remembers it for that merchant next time.

Privacy note: receipt emails that the fixed readers can’t handle are sent to DeepSeek’s servers. Only those emails are sent, never your whole inbox.

## 6. DeepSeek key

- You paste your DeepSeek API key in **Settings**.
- It is encrypted with the Android Keystore and saved only on your phone.
- It is never written into the code, the repo or the APK.
- A **Test key** button checks that it works.

## 7. Daily automatic check

- WorkManager runs a check once a day, only when the phone has internet.
- The app also checks when you open it, and you can pull down to refresh.
- After each check, a quiet notification can show what was added, for example “3 new purchases, QAR 145”.

## 8. Company logos

- Each merchant is matched to a website, for example Uber → uber.com, YouTube → youtube.com.
- The app downloads that site’s logo once and saves it on the phone.
- Unknown merchants get a simple category icon instead.
- You can change a merchant’s logo or website by hand.
- Which logo service to use will be chosen and tested during the build.

## 9. Features

**Core**

- Categories: Food, Groceries, Transport, Subscriptions, Bills, Rent, Shopping, Other. You can add your own.
- Monthly totals by category, and month-to-month comparison.
- Edit, split or delete any purchase. Add a cash purchase by hand.

**Extras you asked for**

- **Budget limits** per category, with an alert at 80% and at 100%.
- **Currency conversion**: purchases in USD or LKR are converted to QAR using a daily exchange rate saved on the phone. The original amount is always kept.
- **Subscriptions screen** with each renewal date and a warning a few days before it renews.
- **Export to Excel** (.xlsx) for any month or date range, saved to your phone or shared.

**Security and quick access**

- **Fingerprint lock:** the app asks for your fingerprint or face (Android BiometricPrompt) when it opens, with your phone PIN as a fallback. It locks again after a few minutes in the background, and can be turned off in Settings.
- **Home screen widget:** three sizes, described under Widgets and notifications below.
- **Last month vs this month:** a card on Home comparing this month so far with the same days last month, overall and per category, with a clear up or down arrow and the difference in QAR.
- **Add cash spend:** a round + button on Home and Transactions opens a quick form (amount, category, merchant, date, note). Cash purchases are marked as manual and count in every total, chart and budget.

**How categories are chosen**

- DeepSeek picks one category for each purchase automatically, from your category list. It never makes up a new category on its own.
- If it picks the wrong one, tap the purchase and move it to the right category in the pop-up.
- The app remembers your fix for that merchant (for example Lulu → Groceries). Later purchases from that merchant are sorted by the rule, with no DeepSeek call.
- You can see and edit these merchant rules in Settings.

**ATM withdrawals and cash**

- ATM withdrawal emails are recognised as **cash withdrawals**, not spending, so they never count twice in your totals.
- Tap a withdrawal to **split** it into parts, each with its own category. Example: QAR 2,000 taken out → QAR 1,500 Rent + QAR 500 spending cash.
- Parts with a category (like Rent) count as spending straight away.
- The rest goes into a **Cash wallet**. Each cash spend you add with the + button takes money out of this wallet, so totals stay correct.
- Home shows how much cash is left in the wallet. A small reminder appears if a withdrawal is still not split after a few days.
- If you never split a withdrawal, it is counted as Other, so nothing is missed.

**Widgets and notifications**

Home screen widgets, built with Jetpack Glance in the same warm style as the app (cream surface, terracotta accent, rounded corners, warm dark mode):

| Size | What it shows | Tap opens |
| --- | --- | --- |
| Small | This month’s total and the change from last month | Home |
| Medium | Category bars against each budget | Home, budgets |
| Large | Month total plus the last 5 transactions with logos | Transactions |

- Widgets refresh after each daily check, after you add a cash spend, and when you open the app.
- A + button on the medium and large widgets opens the add cash spend form straight away.

Notifications, each type in its own channel so you can switch it on or off in Settings:

- **New transactions:** “3 new purchases, QAR 145” after a check. Tap to see them.
- **Budget alerts:** when a category reaches 80% and 100% of its budget.
- **Subscription renewals:** 3 days before a subscription renews, with the price.
- **Weekly summary:** every Friday, your week’s total and top category.
- **Unsplit ATM withdrawal:** a gentle reminder if a withdrawal is not split after a few days.
- **Needs attention:** if Gmail sign-in has expired, the DeepSeek key stops working, or a backup fails.

The app asks for notification permission on first use (needed on Android 13 and newer). Notifications respect quiet hours you set in Settings.

**Notification design**

- **Look:** the app’s own small icon in the status bar, the terracotta accent colour, and the merchant’s logo as the large picture where there is one.
- **Wording:** short, plain and specific. Examples:

| Type | Title | Text | Buttons |
| --- | --- | --- | --- |
| New purchases | 3 new purchases | QAR 145 today: Talabat, Uber, Lulu | View |
| Budget alert | Food at 80% | QAR 800 of QAR 1,000 used, 12 days left | View budget |
| Renewal | YouTube Premium renews Friday | QAR 25 on 20 Dec | View |
| Weekly summary | Your week: QAR 1,240 | Top category: Groceries | Open |
| Unsplit ATM | Split your QAR 2,000 withdrawal? | So your totals stay right | Split now |
| Needs attention | Sign in to Gmail again | New receipts can’t be read until you do | Sign in |

- **One-tap fixes:** a new purchase notification can offer “Fix category”, which opens the pop-up straight away.
- **Grouping:** several new purchases are grouped into one notification, never one each.
- **No spam:** at most one budget alert per category per level, and nothing during your quiet hours.
- **Dark mode:** notifications follow the phone’s light or dark style.

**Widget design**

- Same palette, fonts and corner sizes as the app, with a matching warm dark version.
- Follows Material You widget rules: rounded corners that match the phone’s launcher, clear padding, readable text sizes.
- Clean layouts for each size, tested on small and large phone screens so nothing is cut off.
- Proper previews in the widget picker, so you can see how each one looks before adding it.
- An empty state (“No purchases yet this month”) instead of a blank box.

## 10. UI/UX design

Style: the whole app follows one design language, closely inspired by the Claude app’s look and feel, on every screen, pop-up and widget. It is built with Material 3 in Jetpack Compose, but tuned so it feels like the Claude app rather than a default Android app. The app keeps its own name, logo and icon. It does not copy Claude’s or Anthropic’s logos, trademarks or exact assets.

- **Surfaces:** warm cream and off-white backgrounds, with slightly darker cream for cards. No bright white, no cold greys.
- **Accent:** soft terracotta orange, used only for the main action, the selected tab, key numbers and the + button.
- **Type:** calm serif-style headings (a free font such as Source Serif) with a clean sans-serif body text (such as Inter). Large, simple numbers for totals.
- **Cards:** rounded corners, thin soft borders, almost no shadow.
- **Spacing:** generous white space and a narrow, centred content width, so each screen feels calm.
- **Minimal chrome:** a simple top bar, few icons, no heavy colours or gradients. Text and numbers lead.
- **Navigation:** a simple bottom bar with four tabs, and pop-ups as bottom sheets that slide up.
- **Motion:** soft, short fades and slides, never flashy.
- **Dark mode:** warm charcoal backgrounds (not pure black), cream text and the same terracotta accent. It follows your phone setting.
- **Consistency:** every screen, form, pop-up, chart and the home screen widget use the same colours, fonts, corner sizes and spacing, set once in one shared theme.
- **Colour per category:** muted, warm colours that sit well with the terracotta accent, used the same way everywhere.

| Category | Colour idea |
| --- | --- |
| Food | Warm amber |
| Groceries | Olive green |
| Transport | Muted slate blue |
| Subscriptions | Dusty plum |
| Bills | Sage green |
| Rent | Clay brown |
| Shopping | Soft rose |
| Other | Warm grey |

Bottom navigation with four tabs:

**Home**

- Month picker at the top (swipe left and right to change month).
- Big total spent this month in QAR, with the change from last month.
- Donut chart by category. Tap a slice to see that category’s purchases.
- Budget bars for each category, turning orange near the limit and red over it.
- “Needs checking” card when some purchases need your confirmation.
- Last 5 purchases.

**Transactions**

- List grouped by day, each row with the company logo, merchant name, category chip and amount.
- Search and filters (category, currency, date range).
- Tap a row to open a small pop-up on the same screen (a bottom sheet), not a new screen. It shows a brief of the email the purchase came from:
  - Sender and date
  - Merchant and amount
  - A short AI-written summary of the email, or its first few lines
  - Buttons to fix the category, amount or merchant, and to open the full email in Gmail
- Swipe down or tap outside to close the pop-up.
- Swipe a row to delete it.

**Subscriptions**

- Each subscription with its logo, price, how often it renews, and the next renewal date.
- Monthly and yearly total of all subscriptions.
- Renewal warnings highlighted at the top.

**Settings**

- Google account: signed-in status, sign out, sign in again.
- DeepSeek key: paste, test, remove.
- Budgets per category.
- Main currency (QAR) and exchange rates.
- Daily check time and notifications on or off.
- Export to Excel.
- Light, dark or system theme.

First-time setup: three short screens. Welcome, sign in with Google, paste DeepSeek key (can skip). Then the first scan runs with a progress bar.

Before building, screen mock-ups can be made for you to approve.

## 11. Backup to Google Drive

The app backs itself up to your own Google Drive every day, so a lost or new phone never loses your data.

- **Where:** a hidden app folder in your Google Drive. Only this app can see it, and it does not show up in your normal Drive files.
- **Access:** one extra permission at sign-in (`drive.appdata`), limited to that hidden folder. The app cannot see your other Drive files.
- **When:** once a day in the background with WorkManager, only on Wi-Fi or mobile data as you choose, plus a **Back up now** button in Settings.
- **What:** the whole local database (purchases, merchants, categories, budgets, subscriptions, your edits) and cached settings. Logos are not backed up; they download again.
- **Safety:** each backup file is encrypted before it leaves the phone.
- **History:** the last 7 backups are kept, older ones are removed, so you can go back a few days if something goes wrong.
- **New phone:** install the app, sign in with the same Google account, and it offers to restore your latest backup.
- **Settings:** shows the last backup time and lets you restore or turn daily backup off.

The DeepSeek key is not backed up. You paste it again on a new phone. An option can be added later to back it up protected by a passphrase only you know.

Google Cloud setup also needs the Google Drive API turned on and the `drive.appdata` scope added on the consent screen.

## 12. Smoothness, animations and 120 Hz

The app must feel like a polished, professional app: smooth at 120 Hz or more, with clear layouts where everything is easy to find.

**Smooth at 120 Hz+**

- The app asks the phone for its highest refresh rate (120 Hz or more where the screen supports it), using Android’s display mode and frame rate settings.
- Target: each frame drawn in under about 8 ms, so scrolling and animations never stutter.
- Heavy work (reading Gmail, DeepSeek calls, database, charts maths) always runs in the background, never on the screen thread.
- Long lists use lazy loading, and logos load from the phone’s cache, so scrolling stays fast.
- A baseline profile is shipped with the app, so it opens and scrolls fast from the first launch.
- Some phones’ battery saver can still limit apps to 60 Hz. That is a phone setting, not the app.

**Proper animations**

- Smooth screen changes between tabs, and shared-element moves (a logo or amount glides into place).
- Charts animate in: the donut chart grows, and budget bars fill up.
- The transaction pop-up slides up and follows your finger when you drag it.
- Numbers count up when the month total changes.
- Small touches: press feedback on buttons, gentle list item animations, pull-to-refresh.
- Animations stay short (around 200 to 400 ms) and follow the phone’s “reduce animations” setting.

**Clear and easy to find**

- Four tabs only, with clear icons and labels.
- The most important number (this month’s total) is always at the top of Home.
- Search is always one tap away on Transactions.
- Empty states and loading states are designed, so no screen is ever blank or confusing.
- Large tap targets and readable text sizes, including support for bigger system font sizes.

**Testing quality**

- **Design review checklist** for every screen, pop-up, widget and notification: right colours, fonts, spacing, light and dark mode, big font sizes, empty and loading states, no cut-off text.
- **Unit tests** for each receipt reader, the currency conversion, the ATM split, the cash wallet and every total, so the numbers are always correct.
- **Screenshot tests** that catch any change in how a screen looks.
- **Macrobenchmark tests** for start-up time and scrolling smoothness at 120 Hz.
- **Frame checks** with Android’s profiling tools to find and fix any slow frames.
- **Real-phone testing** on your own phone with your real receipts.
- **Your review** before each release: you try the build and nothing ships until you are happy.

This process catches and fixes most mistakes before you see them. No app can promise zero bugs, so any issue you find later gets fixed in the next build.

## 13. Build milestones

1. **Project setup**: Kotlin + Compose project in the repo, theme, navigation, empty screens.
2. **Google sign-in and Gmail reading**: Google Cloud setup, sign-in, fetch receipt emails.
3. **Database**: Room tables for purchases, merchants, categories, budgets and subscriptions.
4. **Receipt readers**: fixed readers for your main senders, then the DeepSeek fallback and the secure key.
5. **Screens**: Home, Transactions, Subscriptions and Settings with charts and logos.
6. **Daily check**: WorkManager job, refresh on open, notifications.
7. **Extras**: budgets and alerts, currency conversion, subscription warnings, Excel export.
8. **Testing and APK**: test with your real receipts, fix mistakes, build a signed APK to install.

## 14. What you will need to do

- The Google Cloud setup in section 3.
- Get a DeepSeek API key from the DeepSeek platform and add some credit.
- Install the APK on your phone and test it with your real receipts.
