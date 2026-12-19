# Tally — personal budget tracker for Android

## Transaction sources in 1.9.0

Open **Settings → Transaction sources**. Email is the default. Select Off to pause automatic imports while keeping manual entry. Switching sources preserves existing transactions. Pausing email does not disconnect Google Drive.

For SMS, choose one or more banks from the inbox picker or enter the exact sender ID or phone number, configure a DeepSeek API key, select SMS, review the disclosure and grant Android permission. Android delivers incoming SMS events to the receiver. Tally checks the sender before processing the body. The optional picker requests READ_SMS and queries only the address column of received texts. It does not import old payments. Some devices and installers restrict SMS permissions. Sender names can be spoofed.

Tally filters common authentication and promotional messages locally. It masks long numbers and sends candidate financial text to DeepSeek for classification, which can incur API charges. Filters can miss sensitive details. Processing requires a network connection and Android can defer it. Only confirmed transactions with a matching amount and currency are imported. Unsupported formats can be skipped. Review results against your bank statement.

**Settings → Messages used** shows the current book’s imported payments and masked SMS text or email briefs. Masked SMS evidence is stored with transactions and included in enabled backups. SMS permissions and approved senders are device-specific.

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
