# Desktop app

The Windows app moved from Compose Desktop to React in version 1.4. This page says how the new one is built, in what order, and what is left of the change.

| | Where | State |
| --- | --- | --- |
| The app | `desktop/` and its service, `android/server` | Installed and in use |
| The one before | `android/desktop` | Replaced; frozen, and the reference for what is missing |

**Frozen** means: `android/desktop` keeps building and its tests keep passing, because it is what to go back to. It gets no new features or restyling. It is deleted in step 5 below, not before.

## How it fits together

```text
React pages (desktop/)
    ↓  JSON, on this computer only
Kotlin service, :server on :core        ← the phone's sync will reach this too
    ↓
SQLite, %APPDATA%\Summa
```

- **React draws and asks; Kotlin decides.** Figures, warnings, validation of what is saved, recurrence, splits, duplicates, backup and sync stay in Kotlin over the canonical SQL. React formats cents, sorts and filters rows it was given, and checks that a field is filled in.
- **Rules move down, not across.** `:core` already has the repositories and finance rules. Those of filling in, saving, refunding and deleting a movement are in `core/.../ui/movements/` (`MovementReferences.edited`, `MovementSaver`, `MovementDeletion`), called by the phone and the service alike. When a page needs one, move it to `:core` and have the phone call it there. Never rewrite it in TypeScript. The ViewModels themselves are not reused: they hold the state of a screen, which React holds itself.
- **Nothing is hosted.** The installed app is a Tauri window (Windows' own WebView2) that starts the Kotlin service, with its own Java, and stops it on quitting. The service listens on `127.0.0.1` only, on a free port, and refuses a request without the key it was started with. The window (`desktop/src-tauri/src/main.rs`) makes the key, hands it over on the service's standard input and passes the page's requests on, so neither key nor port is ever in the page. The service ends when that input closes, even if the app is killed.
- **What they say to each other** is `Ledger.kt` in `:server`, mirrored by `desktop/src/data/api.ts`. One read gives the whole ledger a page shows; every write answers done, a problem on a field, or a question to accept, as codes that React words in Catalan. Amounts are sent as typed and read by Kotlin. A form whose fields depend on each other travels whole: the page sends it as it was and as it was changed, and gets it back with what follows from the change (`use-movement-form.ts`), so typing never waits and no rule is repeated in the page. After each write, and when the window gets the focus back, the page reads again.
- **Only the installed Summa opens the real data.** It asks the service for it by name (`--installed`): `%APPDATA%\Summa`, where the Compose app left it, and on its first start that app's backup folder, pairing and other settings too (`SettingsBook.adopt`). Development and "Summa prova" have databases of their own, with invented data (`tools/create_portfolio_demo_db.py`). Each listens for the phone only once sync is turned on in it, which it cannot do while another is listening.

## Interface rules

- **Search first, always.** Before adding anything to a page, look in `src/components` for a shared component that does it, and use it; then for a library; only then write one, and share it if another page would need it. A page gives the shared parts its columns, filters and actions, and little else.
- The table carries the information. No side panel and no split view. The look to aim for: Linear, Stripe's dashboard, Airtable, Koyfin, Attio, AG Grid.
- Accounts, people, trips, categories, tags, goals and recurring items have a page of their own, which a row opens.
- Forms are dialogs: the cursor in the first field, Ctrl+Enter saves, Escape closes and gives the keyboard back to the table. One that has been changed asks before it is left, however it is left (`changed` in `FormDialog`).
- Ctrl+K finds everything from anywhere (`pages/search.tsx`): the pages, what has a page of its own, and the movements, which open in their form over the page one is on.
- A movement's concept offers those already used, the way they are written most, and brings the category it last had when none is chosen (`names.ts`). Nothing is taken unless it is picked.
- Deleting happens at once and can be undone (Ctrl+Z or the notice). Everything in the right-click menu is also reachable by keyboard.
- Going back (the button, Alt+← or the mouse's) finds a page as it was left, its month, its filters and its scroll, by its place in the history (`useKept`); opened from the menu it starts afresh.
- No totals invented in the interface: a figure comes from Kotlin or is not shown.
- Catalan copy lives in `desktop/src/strings.ts`. Use the phone's words (`android/ui/src/androidMain/res/values/strings.xml`).

## Look

Agreed with the owner on 2026-12-20, after comparing alternatives in both themes. The values are in `desktop/src/index.css`; a page uses their names, never a colour of its own.

- **Frame.** Solid forest sidebar in both themes, and the page as a sheet laid on it. Inside the sheet, hairlines part things; only what floats over the page has a shadow.
- **Header.** One line: the page's name, its tabs, then the one filled button on the right, in the same place on every page. The search goes before the filters where a list has them, and beside the button where it has none. The ways of looking at a page are a `Segmented` too, with the same sliding mark as in the forms, in a type's colour where they are types.
- **Top of the window.** The sidebar goes up to it: Summa's ribbon (`public/logo.svg`) and its name in Newsreader, the phone's title face, which is used for nothing else here; the button that folds the menu; and below them the search of the whole app. Over the page is the app's own title bar (`TitleBar`), in the sidebar's colour, in the place of Windows': back, and the window's buttons, in Windows' own icon font. Windows' menu of places over the maximise button comes from `src-tauri/src/snap.rs`. A dialog's shade starts below, so that the window can always be moved and closed.
- **Navbar.** The mark of the page one is on slides, its icon in the ribbon's sage. An entry tells its keys under the pointer. Folded, every icon stays exactly where it was, and the menu opens over the page while the pointer is on it. Folding lays the page out once and slides pictures of before and after (a view transition): never animate the width of the page.
- **Icons.** In the title bar and the navbar, Microsoft's Fluent ones, filled (`fluent-icons.tsx`), at the 20 pixels they are drawn for: at another size their edges blur on a screen at 100 %. In the pages, lucide's.
- **Type.** Inter for everything: 13 px, 12 for tags, counts and column names, 15 for the page's name.
- **Money.** Always two decimals, on the right, in figures of equal width, the cents in the same style as the euros (`Amount`).
- **Green.** The brand marks what can be pressed, what is picked and where you are; never an amount. Income is a lighter green and always has its sign. Spending is plain text. Colour on a figure is for what is out of the ordinary.
- **Tables.** Rows of 34 px, lines between rows only. Rows that go under another are indented and fold with it, also with ← and →; what is folded is remembered, like the columns. A picked row has a tint and its box ticked, so it does not rest on colour alone. Every row ends in a ⋯ that opens the right-click menu. Columns are moved and hidden from one list (`ColumnControl`), and the table follows while one is dragged. A column is as wide as what it says (`DataTable` measures it); without room for all, what is rarely as long gives way first, and searching or filtering moves nothing. One dragged keeps its width until a double click on its edge. A month's heading is a row like the rest, in smaller type, and carries what its movements in sight come to, a refund counting with its expense, whatever its own date.
- **Filters.** As many as fit in one line over the table; the rest wait under `Més filtres`. One in use is tinted and never put away. A category brings the ones inside it.
- **Categories to choose from.** The ones inside another are indented under it (`categoryOptions`). For a movement, one that has others inside only heads them, as on the phone.
- **Forms.** `FormDialog`. A form about one thing leads with its icon tile and its figure, on a band tinted with its colour (a category's, with the colour of its type), and hangs from its top. Rare fields open beside the first ones (`aside`), so neither that nor a change of type alters its height.
- **Several at once.** With more than one row picked, a bar over the table says what they come to and offers only what can be done to all of them: category, trip, tag, account, delete. The service checks it again, and each can be undone (Ctrl+Z, or the notice). Amounts, dates and sharing are changed one by one.
- **Choosing among a few.** `Segmented`, whose mark slides to the chosen one; a movement's type takes that type's colour (`--expense` is only for this and the type tabs). Motion answers an action, lasts about a quarter of a second, and stops for whoever asks Windows for less of it.
- **Dates.** Day and month; another year adds two digits. A month's name, wherever one goes from month to month, opens the others (`MonthPicker`).
- **Key figures.** A list has them in its filters' row, small and all alike (`KeyFigures`), always for what is in sight and added up by the service. On a page about figures one leads, with its twelve months as a line across the rest of the width (`Lead`): what there is, or what this month came to, and the rest follow, smaller. Inici leads with one account, chosen there, on a card tinted with its colour, which its chart takes too (`MoneyCard`), and what is on it follows from what the account is for: its days before and after today; for one that keeps money for goals, how full each is; for a shared one, whose it is and what is to be put in it; and for cash, or one that hardly moves, its last movements. Comptes keeps its figure and chart small (`small`), because the accounts matter more there: one equal card for each below, two across, all of it tinted with the account's colour. Objectius does the same with a card that its goal's colour fills as money is put aside (`GoalFill`), and what to do next on it; over them, each account parted by what is reserved in it and what is free. Persones has who owes on the left and who is owed on the right, each side under its total, and on each card which way the money goes, in words, and what for; some can be owed each way with one person, and it is told apart. A person's page is a receipt of what is pending, beside everything shared, parted by when nothing was; what came before that is told more quietly (`faded`). Recurrents is one month as a line of its days (`MonthLine`): over it what is paid and what is to come, under it what waits to be recorded, with its button; a narrow window, or a crowded month, has it day by day. Below, a bar for each category with what is paid and what is still to be. Its other view, Llista, is a table with rows of two lines (`tall`), under categories, each with what it comes to a month, or by date; the page opens in the one it was left in. An item's page is a card of what it is and what comes next, beside its payments in stages, one for each price it has had, or for each year when the amount changes every time. Time goes one way in each: to the right along the line, down in the stages. Categories is one month in a table of close rows, because there are many: each has a bar as long as its part of the month, parted by the ones inside it, with a mark where its average falls (`ShareBar`); those inside start folded. A limit is a bar and its amount (`BudgetCell`), and the rest is told under the pointer. A category's page is a card tinted with its colour, what the most of its year goes on by the movements' concepts, and its months, one of which can be picked. The average is that of the twelve months before the one shown; coming to less than it is told as good news only when the month is over. Viatges is one table for each type of trip, because what matters is one trip against another: over each column its trip as a card tinted with its colour, with what it cost and its budget, those to come first and then from the last to the first; down the side what the money went on, by tag or by category, with what had none at the end. A cell has a bar in the colour of its line, as long as its part of the largest one, for the whole trip or for a day of it, and the last column is what it usually comes to. The first column stays while the trips go by. Tags are part of Viatges and have no page of their own in the menu: the ones not used yet are in one line under the table, and each opens its page, a card of what it usually comes to, its part of each trip and its movements under their trips; a trip that is gone is told only there. A trip's page is its card with its budget, its days as stacked columns, booked before and paid after told apart; under them its movements down a line, oldest first (`Timeline`), with what it went on beside them, each with what it is a day, or in a table. Elsewhere, no grid of equal cards.
- **Charts.** Always Recharts, through `components/ui/chart`, and written in `components/charts`: none is drawn by hand with HTML, CSS or SVG. A lone meter in a cell or a budget is not a chart. Income is `--chart-3` and spending `--chart-4`, told apart by lightness too, for a colour-blind reader; a figure by itself is `--chart-1` and what it is compared with `--chart-2`. One axis, thin marks, hairline grid, and the same figures as a table. Categories have their colour on the icon, not on the bar, except where the bars are the categories themselves (`Bars`). In Comptes net worth is told by how much it changed each month (`Changes`), up in the income colour and down in the spending one, with no axis of figures. Budget bars are plain, and red only past the limit, which the words also say.
- **Contrast.** Text reaches 4.5 on the page, on a picked row and on what floats, in both themes. Measure it when a value changes.

## Order of work

1. **Link.** Done: Moviments reads and writes through `:server`, which also took the database over from `android/desktop`. It listens for the phone too (`PhoneLink`).
2. **Package.** Built: `npm run package:trial` in `desktop/` makes "Summa prova", an app of its own beside the real one, with its own name, folder and a copy of the invented data. Opening to the movements on screen takes about 1.1 s (3.8 s the first time ever); the installer is 44 MB (the current one is 128 MB); memory is about 700 MB, like the current app's; nothing stays behind after closing or killing it, and a second start ends by itself. This was the point to turn back, and the owner went on.
3. **Pages**, one at a time. The movement form, which every page opens, came first and is done. The look was agreed next and is the one in [Look](#look). From here each page is built from the shared components, adds the one it lacks when it needs it, and waits for the owner's review before the next. The order is Comptes, then Categories, Etiquetes, Viatges and Persones, then Objectius, Recurrents and Pressupostos, then Anàlisi, and Inici last, because it sums up the others.
4. **Settings, backup, restore, sync and first run.** Built.
5. **Replace.** The installer is built: `npm run package` makes Summa itself, under the real name, in the Compose app's folder and on its data, backups and pairing. Being no MSI it cannot upgrade that one in place, and stops until it is uninstalled (`installer.nsh`), which leaves its data where it is. The owner uses it since 2026-12-23. What is left is to sync with the real phone. Only then delete `android/desktop` and the desktop-only parts of `:ui`.

## Checklist

What the Compose app did, and where to read how. A page is done when its line is true in the new app; leaving something out on purpose is fine, but write it here. Files are in `android/desktop/src/main/java/com/gestorfinances/desktop/` unless the path says otherwise.

### Moviments — `MovementsPage.kt`, `MovementTable.kt`, `MovementActions.kt`

- [x] Table by month: sort, resize, hide columns, fold a month, several rows at once
- [x] Search, here and in the whole app, type tabs, filters that add up (category, account, date, amount and the rest)
- [x] Edit, duplicate, refund, change category, delete with undo; shortcuts and right-click menu
- [x] Through Kotlin and the phone's rules, on an invented database until step 5
- [x] Correct a contribution
- [x] Correct a refund, in its account or from its expense's menu, or a settlement, as if it were not there yet
- [x] Opened by other pages already filtered (`openInMovements`): a category and its month, a trip, a person, or what a figure of Anàlisi is made of

### Movement form — `MovementFormDialog.kt`; `android/ui/.../ui/movements/`

- [x] Expense, income and transfer with their common fields
- [x] Sharing: equal, percentages or amounts; shared account defaults; income shared between members. Who paid is chosen among the accounts ("Pagat per Anna"), not in a field of its own as on the phone
- [x] Recurring: start a series, match an expected one, stop or detach it when editing
- [x] Warnings before saving: possible duplicate, a split that would be lost
- [x] One-time mark, beneficiary, trip and compatible tag; create a category or a person without leaving
- [x] Opened in an account, a category or a tag, from its page
- [x] Opened with something already filled in, by the pages of trips and people

### Comptes — `AccountsPage.kt`

- [x] Net worth and its change in each of twelve months, and a card for each: balance, share held, change this month, last movement or what is reserved, free; reorder
- [x] An account: balance, ownership, goals saving in it, and its statement with the balance after each movement, shown only when it reconciles
- [x] Forms: account, shared account and its members, contribution and withdrawal, archive

### Inici — `HomePage.kt`

Today and the weeks to come; what is behind is Anàlisi's. The app opens here.

- [x] One account leads, picked and remembered: its balance, how low it will go before the next income, and its last thirty days followed, dashed, by the next thirty with only what is known, each payment by its icon (`Ahead`)
- [x] The month as Pressupostos' own bar and this week day by day, the latest movements, the accounts, and a trip under way or a week from starting
- [x] What waits in one list (Pendent): payments to record, the phone's warnings, which can be dismissed, and who owes whom; last month's review in the first seven days. The warnings look two weeks ahead, as the phone's do. Nothing is sent to Windows

### Recurrents — `RecurringPage.kt`

- [x] One month at a time as a line of its days, with what is paid, to pay and to come in; further ahead, paused and ended below, with the cost per month and per year. Its expenses by category as bars. Or all of them in a table, by category or by date, with how this month's stands. What is months behind counts as one year, not as the year and its arrears
- [x] An item: what comes next, and its payments by price or by year; confirm, skip (with undo), link a movement, pause, end; price-change question. Deleting is only for one with no payments
- [x] What is due is offered once per start, one by one or all at once, taken back together; detection of repeated movements

### Pressupostos — `BudgetsPage.kt`

- [x] The month against its plan, led by its categories: what comes in as one bar parted by what each took of it, with what is kept at its end, the part pointed at told in full and opened by a click (`SplitBar`), their limits below it, spent "de" limit first and paler what is still to be paid, those gone over on top and last the other categories, one by one in a block of their own, whose limit is what those leave of the month's; beside them its weeks, each opening to what it went on, the payments to come, and what is kept. A limit counts recurring payments too. A month that is over keeps its limits, but not what was then set aside
- [x] Recent months against the plan (Mesos): each limit month by month, in red where it went over the limit it had then
- [x] Plan editor: what comes in less what to save is the limit, whichever is typed; the first one suggests limits from the last three months. A limit by itself is set from Categories' own window

### Persones — `PeoplePage.kt`

- [x] Who owes what and what for; settling up tells what the payment covers before it is saved; the message can be read and changed before it is copied; a person's balance, history, settle up, expense they paid, message to copy
- [x] Form, delete with undo

### Viatges — `TripsPage.kt`

- [x] Active, planned and finished trips; a trip's cost against its budget, per day, by category and by tag
- [x] Form, delete with undo
- [x] Set a trip's budget from its page, its form or its menu, change it and take it away

### Categories — `CategoriesPage.kt`

- [x] Spending and income apart, a month at a time: a tree that folds, with each one's share of the month, its limit in the current one, how far it is from its average, and its year; what has no category too
- [x] A category: its month, its limit, the ones inside it, what the most of it goes on, its months and its movements; one used for both sides shows them apart
- [x] Form, a new one inside another, delete with undo
- [x] Set, change and take away a category's limit, monthly or yearly, from its page or its row's menu
- [x] From a category to Anàlisi

### Etiquetes — `TagsPage.kt`

- [x] A spreadsheet of tags against trips for each type of trip, whole or by day, inside Viatges
- [x] A tag: what it usually comes to per trip and per day, its part of each trip, and its movements by trip; a new one only when there is a trip to put it in
- [x] Form, delete with undo
- [x] From a tag to its trips

### Objectius — `GoalsPage.kt`

- [x] Goals as cards, the next due first and the paused and completed ones small below, with reserve and release, pause, complete, delete with undo; what each account has reserved and free

### Anàlisi — `AnalysisPage.kt`, `AnalysisCharts.kt`, `AnalysisTables.kt`, `AnalysisComparison.kt`, `AnalysisInterval.kt`

- [x] A month or a year, of all the accounts or one, against the month before unless another is chosen: any other month or year, the average of up to twelve months before it, or nothing; all of it kept from one tab to the next. A period under way compares up to the same day, and a year known only in part is not compared with. Any interval of days is left out on purpose
- [x] Resum: what was spent leads, with the twelve months, the month's pace, where it went, with the categories inside one on request, what changed, the biggest, fixed and variable, and net worth, each opening the tab that goes further
- [x] Què ha canviat: from one period to the other step by step, the pace, and every category's difference
- [x] Categories: each against the comparison, one of them in full beside them, and the month-by-month table whose figures open their movements. Trips count as rows of their own
- [x] Fix i variable: each kind in a card of its colour, the way the money takes from what comes in, through the kinds, to the categories and what is kept (`Flow`, Recharts' Sankey), and by month, by recurring item and by day of the week; Estalvi i patrimoni, by month and through the year, with where it comes from and where it is

### App — `Shell.kt`, `SettingsPage.kt`, `DesktopSettings.kt`, `Restore.kt`, `SyncListener.kt`, `SingleInstance.kt`, `OnboardingScreen.kt`, `TitleBar.kt`

- [x] Folding side menu, light and dark theme, and how large everything is drawn (100, 110 or 125 %)
- [x] System theme; the title bar is the app's own, with the page's colours
- [x] One window: a second start brings it forward
- [x] Window size and place remembered
- [x] First run: a first account with the starter categories, the phone's data by pairing, or a backup. It is shown while no account has ever been made, so the phone's data ends it by itself
- [x] Configuració: whether the data is safe leads, in words and by its colour, with the last fourteen days and which have a backup, the folder and the switch for closing; then the theme as small pictures, the phone, the data and the shortcuts
- [x] Backups: folder, whose first backup is made on choosing it, now, on close when something changed, ten newest kept, a failure shown next time
- [x] Choose that folder in Windows' own dialog, which the service opens (LWJGL's NFD), so it works in development too
- [x] Restore one of the folder's backups from a list, or any other file, saying what is lost and keeping what it replaces; a copy before a schema migration; refuse a file from a newer version
- [x] A file that does not open, or that a newer version wrote, has a screen of its own, to go back to a backup (the file is kept under another name), try again or reach the folder. So has a service that does not start; one that stops later is started again from the page, with an open form as it was. The interface learns which from `/api/start`, the only thing the service answers whatever happened to the data
- [x] Sync: pairing code, how it stands, stays in the tray, start with Windows (see [sync.md](future/sync.md)). Rounds with the phone wait their turn with the page's own requests, so neither runs in the middle of the other. In the tray the window is closed, not hidden, because the page is most of the memory; its icon is there only then. With another program on the port, such as the current app, the page says so and it tries again by itself
- [x] The pages are read again when the phone's changes arrive, leaving an open form alone
- [x] Shortcuts: Ctrl+N makes a new one of what the page is about, Ctrl+1…9 and 0, Ctrl+, and the table's own. A browser keeps some of them for itself; the window does not

## Facts to keep

- Backups are named `gestor-finances-desktop-backup-v1-<snapshot version>-<UTC time>.gfbackup`, so that in a shared folder the phone and the computer never prune each other's.
- Settings live outside the database, so a restore does not change them: the current app's in the user's preferences (`SUMMA_PROFILE` gives a trial run its own), the new one's in `settings.properties` beside its database, so the invented one can never use the real one's. The theme and the tables' columns stay in the window.
- The current installer comes from `.\gradlew.bat :desktop:packageMsi` in `android/` and needs a full JDK 17+ with `jpackage`.
