# Tally — Gmail budget tracker (Android)

A personal Android app, written in Kotlin with Jetpack Compose, that reads receipt emails from Gmail (read-only), sorts each purchase into a category with fixed rules and DeepSeek as a fallback, and shows monthly spending with charts, budgets, subscriptions, widgets and notifications.

Everything runs on the phone. There is no server. Data is stored locally (Room) and backed up daily to a hidden Google Drive app folder.

- Full plan: [docs/PLAN.md](docs/PLAN.md)
- Design: warm, calm look inspired by the Claude app (cream surfaces, terracotta accent, serif headings, rounded cards, warm dark mode). The app has its own name and icon.

## Status

All eight milestones are done. Signed releases are on the [Releases page](https://github.com/chanuka789/gmail-budget-tracker/releases).

### What's new in 1.3.0

- **Chat with DeepSeek:** a Chat tab in the bottom bar answers from your own spending, draws charts, warns about budgets and spots forgotten subscriptions. It can add, edit, split and delete payments, set budgets, a savings goal and the shown currency, and it asks before every change.
- **Receipts in the chat:** add a photo (camera or gallery) or a PDF receipt.
- **PDF receipts in Gmail:** receipt emails whose details are only in an attached PDF are read too.
- **Always the latest DeepSeek Flash model**, picked from DeepSeek's model list, with `deepseek-flash` as the fallback. Slow or busy answers are retried.
- **Gmail:** Promotions, Social, spam and trash are skipped (Updates stays in). New mail is checked about every 15 minutes; older mail only through Scan older emails, which now carries on where it stopped.
- **Your own categories:** add, rename, recolour and remove categories.
- **Home:** month-to-month comparison and a savings goal with an on-pace check. All amounts can be shown in one currency.
- Google Wallet notification reading is not included, because Google Play Protect blocks apps that ask to read notifications.

### Privacy

No keys, passwords or personal data are stored in this repository. The DeepSeek key is entered in the app and kept encrypted on the phone. Gmail access is read-only.
