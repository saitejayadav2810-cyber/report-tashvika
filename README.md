# Report Tashvika

Coworker daily work report app for Tashvika India Food Pvt. Ltd.
Each employee gets a private Google Sheet, records daily tasks in
the app, and syncs two ways with that sheet. Admins manage
employees, roles, keys and app settings from inside the app.

Report Tashvika is a separate app from the personal ReportBuddy
app. The owner's ReportBuddy sheet can be linked to the first
admin account so both apps read and write the same report data.

## How it works

- **One master registry + one sheet file per employee.** Google
  Sheets sharing is file-level, so employees never share one
  master file with per-person tabs. The backend keeps an
  admin-only master registry and creates one private spreadsheet
  file per employee.
- **Login by employee ID + key.** Signup asks name,
  employee ID, mobile number, designation and a self-created
  key. Keys are
  stored only as salted hashes. The app never sends or learns a
  sheet ID; the backend routes every request to the logged-in
  employee's own sheet.
- **Forgot key = ask an admin.** An admin sets a temporary key;
  after login the employee must save their own key.
- **Direct sheet access.** When enabled by an admin, an employee
  can open and edit only their own sheet. Sheet edits sync back
  into the app (two-way sync, pull first, dirty phone rows win).
- **Storage live file.** Storage is automatic: no folder pick
  and no permission prompt. The app keeps
  `Report_Tashvika_<EmployeeID>_Live.xlsx` plus backups in
  `Download/Report Tashvika` on the phone. Edits to the live
  file are imported back and pushed to the sheet; app and sheet
  changes rewrite the live file.
- **Employee sheets are exact clones** of the owner's
  ReportBuddy sheet (logo, company name, title, headers,
  colours and all formatting), with only the data rows cleared.
- **Mail signature** uses each employee's own name and
  designation with the company name.
- **Report format** matches ReportBuddy exactly: title row
  `To-do List`, headers `TASK | PRIORITY | STATUS | START DATE |
  DUE DATE | % COMPLETE | (blank) | NOTES`, column G always
  empty, merged Sunday/Holiday rows (yellow) and Special rows
  (light orange).

## Admin

The first admin is created by the owner during backend setup
using the setup code stored in the backend project's script
properties (owner-only). The installed app has no admin setup
option; admins simply log in. Admins can:

- add employees and other admins,
- edit name/mobile/designation, change role, disable or
  enable accounts,
- reset a forgotten key to a temporary key,
- open any employee sheet,
- turn open signup and direct sheet access on/off,
- change the minimum key length.

The backend re-checks the admin role on every admin call.

## Repository layout

- `app/` — Android app (Kotlin, Jetpack Compose, Material 3).
  Package `com.saiteja.reporttashvika`.
- `apps-script/Code.gs` — Google Apps Script backend (master
  registry, employee sheets, auth, sync, admin actions).
- `tools/run-tests.sh` — JVM unit tests (logic, auth, XLSX
  round trip, sync merge).
- `tools/build-apk.sh` — manual APK build used for releases.

## Backend setup (owner)

1. Create a new Apps Script project and paste
   `apps-script/Code.gs`.
2. Optional: set script property `SAI_REPORTBUDDY_SHEET_ID` to
   the owner's existing ReportBuddy sheet ID so the first admin
   account uses that same sheet.
3. Run `setupReportTashvika()` once and approve permissions.
   It creates the master file, the reports folder and the admin
   setup code (Project Settings → Script properties).
4. Deploy as a Web app: Execute as **Me**, access **Anyone**.
5. Create the first admin with the `adminSetup` action using
   the setup code from script properties. After the first
   admin exists, the backend refuses further setup calls.
6. Build the APK with the deployment URL injected (below)
   and install it. The admin logs in like any employee.

## Build

The backend URL is injected at build time and never committed:

```bash
REPORT_TASHVIKA_ENDPOINT="https://script.google.com/macros/s/<deployment>/exec" \
VERSION_CODE=1 VERSION_NAME=1.0.0 \
bash tools/build-apk.sh
```

Contributors can also point a build at their own backend from
Settings → Advanced → Backend URL override.

Run tests:

```bash
bash tools/run-tests.sh
```

## Security notes

- No secrets in this repo: no tokens, sheet IDs, setup codes or
  deployment URLs. The endpoint is a public identifier; security
  comes from employee keys checked server-side, failed-key
  lockout, and admin-only master access.
- Employee keys are encrypted on the phone (Android Keystore)
  and stored server-side only as salted SHA-256 hashes.
- Direct sheet access uses a per-employee file link disclosed
  only after key login. Admins can turn it off; turning it off
  makes employee files private again.
- Local rows are cleared on logout and when a different
  employee logs in on the same phone.

## Contributing

See `CONTRIBUTING.md`. Keep the sheet contract intact: column G
stays empty, one merged task row per day in weekly reporting,
and Sunday/Holiday/Special marker behaviour must not change
without matching backend updates.
