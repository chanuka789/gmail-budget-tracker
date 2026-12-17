# Tally — Gmail budget tracker (Android)

A personal Android app, written in Kotlin with Jetpack Compose, that reads receipt emails from Gmail (read-only), sorts each purchase into a category with fixed rules and DeepSeek as a fallback, and shows monthly spending with charts, budgets, subscriptions, widgets and notifications.

Everything runs on the phone. There is no server. Data is stored locally (Room) and backed up daily to a hidden Google Drive app folder.

- Full plan: [docs/PLAN.md](docs/PLAN.md)
- Design: warm, calm look inspired by the Claude app (cream surfaces, terracotta accent, serif headings, rounded cards, warm dark mode). The app has its own name and icon.

## Status

| Milestone | State |
|---|---|
| 1. Project setup, theme, navigation, Home screen with sample data | In progress |
| 2. Google sign-in and Gmail reading | Not started |
| 3. Database (Room) | Not started |
| 4. Receipt readers + DeepSeek | Not started |
| 5. All screens | Not started |
| 6. Daily check, notifications | Not started |
| 7. Extras (budgets, currency, subscriptions, export, backup, lock, widgets) | Not started |
| 8. Testing and signed APK | Not started |
