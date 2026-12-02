# Contributing to Report Tashvika

Thanks for helping improve Report Tashvika.

## Ground rules

- Never commit secrets: no tokens, sheet IDs, setup codes,
  deployment URLs, employee data or keys.
- Keep the sheet contract: title row `To-do List`, the 8
  headers in order, column G always empty, real dates in
  START/DUE, percent as a decimal, merged Sunday/Holiday rows
  in yellow and Special rows in light orange.
- The backend must keep routing by employee ID + key. The app
  must never send or store another employee's sheet ID.
- Admin actions must stay admin-checked on the server side.

## Local setup

1. Deploy your own backend from `apps-script/Code.gs`
   (see the README backend setup section).
2. Build with your endpoint injected:

   ```bash
   REPORT_TASHVIKA_ENDPOINT="https://script.google.com/macros/s/<deployment>/exec" \
   bash tools/build-apk.sh
   ```

3. Run the tests before opening a pull request:

   ```bash
   bash tools/run-tests.sh
   ```

## Pull requests

- Describe the change and the user-visible effect.
- Include test results.
- UI changes should match the existing theme tokens and
  components (`Rb`, `RbCard`, `RbDialog`) and keep 48dp touch
  targets with content descriptions.
- Backend changes must keep old app versions working where
  practical, or state the required app version clearly.
