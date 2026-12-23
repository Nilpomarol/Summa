# Summa desktop

The Windows app's new interface. Every page, over the Kotlin service in [`android/server`](../android/server) and, while developing, a database of invented data: only the installed app opens the real one. Structure, rules, order of work and what is missing: [docs/desktop.md](../docs/desktop.md).

The service, from `android/`, on `.preview_tmp/summa-portfolio-demo.db`. When there is none, the first line, from the repository root, makes one with invented data; it replaces whatever is there, so not over one in use:

```powershell
python tools/create_portfolio_demo_db.py .preview_tmp/summa-portfolio-demo.db
.\gradlew.bat :server:run    # http://127.0.0.1:5184
```

The interface:

```powershell
npm install
npm run dev    # http://localhost:5183
npm test
npm run build
```

The Windows app. The first opens the real data, in `%APPDATA%\Summa`, and takes the place of version 1.1.6 or earlier, which has to be uninstalled before it; the second, "Summa prova", is an app apart, on a copy of an invented database (`.preview_tmp/summa-invented.db`, made each time it is packaged) that it makes on its first start (`%LOCALAPPDATA%\com.gestorfinances.summa.prova`):

```powershell
npm run package          # installers in src-tauri/target/release/bundle/nsis
npm run package:trial
```

It needs Rust with the MSVC build tools, `JAVA_HOME` as for any Gradle build, and an Eclipse Temurin JDK 21 where Gradle finds it (`%USERPROFILE%\.jdks`), from which the app's own small Java is cut.

- `src-tauri/`: the window and the service's life (Tauri).
- `src/components/ui/`: shadcn/ui, generated; add more with `npx shadcn@latest add <name>`.
- `src/components/`: what every page is made of. `data-table` (TanStack Table and Virtual) is the one table: sorting, resizing, hiding columns, folding sections, selection, right-click menu and keys. `filter-bar`, `option-picker`, `form-parts`, `create-forms` (what a form can create without leaving it), `cells` and `page` are the rest.
- `src/pages/`: a page gives those parts its columns, filters and actions, and little else.
- `src/data/api.ts`: what the Kotlin service sends and takes (TanStack Query). Nothing else calls it.
- `src/strings.ts`: all the Catalan copy.
