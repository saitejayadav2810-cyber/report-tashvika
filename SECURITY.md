# Security

Report Tashvika handles employee work reports and login keys.

- Employee keys are stored server-side only as salted hashes
  and encrypted on the phone with an Android Keystore key.
- The master registry is never shared with employees. Each
  employee's report lives in a separate spreadsheet file.
- Failed key attempts lock the account briefly; admins can
  reset keys and disable accounts.
- Direct sheet links are disclosed only after key login and
  can be disabled by an admin.

Please report security issues privately to the repository
owner instead of opening a public issue with employee data.
Never include real keys, sheet links or employee records in
issues or pull requests.
