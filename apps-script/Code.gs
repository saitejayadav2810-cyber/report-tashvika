/**
 * Report Tashvika — coworker report backend (Apps Script Web App)
 * =================================================================
 * One master registry + one private spreadsheet file per employee.
 * The app never sends a sheet ID: every request carries employee
 * ID + key, the backend checks them (keys are stored only as
 * salted hashes) and routes to that employee's own sheet.
 *
 * SETUP (owner only, once):
 *   1. Paste this file into a new Apps Script project.
 *   2. Optional: set script property SAI_REPORTBUDDY_SHEET_ID to
 *      the owner's existing ReportBuddy sheet ID so the first
 *      admin login uses that same sheet (both apps stay in sync).
 *   3. Run setupReportTashvika() once and approve permissions.
 *      It creates the master file, reports folder and an admin
 *      setup code in Script Properties (owner-only).
 *   4. Deploy as a Web app: Execute as Me, access Anyone.
 *   5. In the app, open Admin setup and enter the setup code to
 *      create the first admin login.
 *
 * Actions: signup, login, adminSetup, changeKey, pull, push,
 * exportXlsx, adminList, adminCreateEmployee,
 * adminUpdateEmployee, adminResetKey, adminSetSettings.
 */

const MARKER_FILL = '#FFFF00';
const SPECIAL_MARKER_FILL = '#F8CBAD';
const SHEET_FONT_COLOR = '#3F3F3F';
const MASTER_PROP = 'MASTER_SPREADSHEET_ID';
const FOLDER_PROP = 'REPORTS_FOLDER_ID';
const SETUP_CODE_PROP = 'ADMIN_SETUP_CODE';
const SAI_SHEET_PROP = 'SAI_REPORTBUDDY_SHEET_ID';
const EMP_HEADERS = ['employee_id', 'name', 'mobile', 'role', 'status', 'key_hash', 'key_salt', 'must_change_key', 'sheet_id', 'sheet_url', 'created_at', 'updated_at', 'last_sync_at', 'failed_attempts', 'locked_until', 'designation'];
const REPORT_HEADERS = ['TASK', 'PRIORITY', 'STATUS', 'START DATE', 'DUE DATE', '% COMPLETE', '', 'NOTES'];

function setupReportTashvika() {
  const props = PropertiesService.getScriptProperties();
  let folderId = props.getProperty(FOLDER_PROP);
  if (!folderId) {
    folderId = DriveApp.createFolder('Report Tashvika Reports').getId();
    props.setProperty(FOLDER_PROP, folderId);
  }
  let masterId = props.getProperty(MASTER_PROP);
  if (!masterId) {
    const ss = SpreadsheetApp.create('Report Tashvika Master');
    masterId = ss.getId();
    DriveApp.getFileById(masterId).moveTo(DriveApp.getFolderById(folderId));
    props.setProperty(MASTER_PROP, masterId);
    const emp = ss.getSheets()[0].setName('Employees');
    emp.getRange(1, 1, 1, EMP_HEADERS.length).setValues([EMP_HEADERS]).setFontWeight('bold');
    const settings = ss.insertSheet('Settings');
    settings.getRange(1, 1, 4, 2).setValues([
      ['key', 'value'],
      ['openSignup', 'TRUE'],
      ['directSheetAccess', 'TRUE'],
      ['keyMinLength', '8'],
    ]);
    settings.getRange(1, 1, 1, 2).setFontWeight('bold');
    const log = ss.insertSheet('Log');
    log.getRange(1, 1, 1, 5).setValues([['time', 'actor', 'action', 'target', 'detail']]).setFontWeight('bold');
  }
  if (!props.getProperty(SETUP_CODE_PROP)) {
    props.setProperty(SETUP_CODE_PROP, generateCode_());
  }
  Logger.log('Report Tashvika setup complete. Master file and reports folder are ready. The admin setup code is in Project Settings > Script properties (owner only).');
  return 'ok';
}

function generateCode_() {
  return (Utilities.getUuid() + Utilities.getUuid()).replace(/-/g, '').slice(0, 24);
}

function doGet() {
  return out_({
    status: 'ok',
    message: 'Report Tashvika endpoint is live. The Android app POSTs JSON here; there is nothing to see in a browser.',
  });
}

function doPost(e) {
  const lock = LockService.getScriptLock();
  try {
    lock.waitLock(20000);
    if (!e || !e.postData || !e.postData.contents) {
      return out_({ status: 'error', code: 'BAD_REQUEST', message: 'Empty request body' });
    }
    let req;
    try {
      req = JSON.parse(e.postData.contents);
    } catch (parseErr) {
      return out_({ status: 'error', code: 'BAD_REQUEST', message: 'Body is not JSON' });
    }
    switch (req.action) {
      case 'signup': return out_(signup_(req));
      case 'login': return out_(login_(req));
      case 'adminSetup': return out_(adminSetup_(req));
      case 'changeKey': return out_(changeKey_(req));
      case 'pull': return out_(pullAction_(req));
      case 'push': return out_(pushAction_(req));
      case 'exportXlsx': return out_(exportAction_(req));
      case 'adminList': return out_(adminState_(requireAdmin_(req)));
      case 'adminCreateEmployee': return out_(adminCreateEmployee_(req));
      case 'adminUpdateEmployee': return out_(adminUpdateEmployee_(req));
      case 'adminResetKey': return out_(adminResetKey_(req));
      case 'adminSetSettings': return out_(adminSetSettings_(req));
      default:
        return out_({ status: 'error', code: 'BAD_ACTION', message: 'Unknown action' });
    }
  } catch (err) {
    return out_({ status: 'error', code: 'SERVER', message: String(err && err.message ? err.message : err) });
  } finally {
    try { lock.releaseLock(); } catch (e2) { }
  }
}

function out_(o) {
  return ContentService.createTextOutput(JSON.stringify(o))
    .setMimeType(ContentService.MimeType.JSON);
}

function fail_(code, message) {
  return { status: 'error', code: code, message: message };
}

// ============================== master store ==============================

var MASTER_CACHE_ = null;
var SETTINGS_CACHE_ = null;
var EMP_SHEET_CACHE_ = null;

function master_() {
  if (MASTER_CACHE_) return MASTER_CACHE_;
  const id = PropertiesService.getScriptProperties().getProperty(MASTER_PROP);
  if (!id) throw new Error('Backend setup is not complete. Run setupReportTashvika() once.');
  MASTER_CACHE_ = SpreadsheetApp.openById(id);
  return MASTER_CACHE_;
}

function settings_() {
  if (SETTINGS_CACHE_) return SETTINGS_CACHE_;
  const sheet = master_().getSheetByName('Settings');
  const values = sheet.getRange(1, 1, Math.max(sheet.getLastRow(), 1), 2).getValues();
  const map = {};
  values.slice(1).forEach(function (r) { map[String(r[0])] = String(r[1]); });
  SETTINGS_CACHE_ = {
    openSignup: map.openSignup !== 'FALSE',
    directSheetAccess: map.directSheetAccess !== 'FALSE',
    keyMinLength: Math.min(64, Math.max(4, Number(map.keyMinLength || 8) || 8)),
  };
  return SETTINGS_CACHE_;
}

function publicSettings_() {
  const s = settings_();
  return { openSignup: s.openSignup, directSheetAccess: s.directSheetAccess, keyMinLength: s.keyMinLength };
}

function setSettings_(openSignup, directSheetAccess, keyMinLength) {
  SETTINGS_CACHE_ = null;
  const sheet = master_().getSheetByName('Settings');
  sheet.getRange(1, 1, 4, 2).setValues([
    ['key', 'value'],
    ['openSignup', openSignup ? 'TRUE' : 'FALSE'],
    ['directSheetAccess', directSheetAccess ? 'TRUE' : 'FALSE'],
    ['keyMinLength', String(keyMinLength)],
  ]);
}

function log_(actor, action, target, detail) {
  try {
    master_().getSheetByName('Log').appendRow([new Date(), actor || '', action, target || '', detail || '']);
  } catch (e) { }
}

function employeesSheet_() {
  if (EMP_SHEET_CACHE_) return EMP_SHEET_CACHE_;
  const sheet = master_().getSheetByName('Employees');
  try {
    const lastCol = EMP_HEADERS.length;
    if (String(sheet.getRange(1, lastCol).getValue() || '') !== 'designation') {
      sheet.getRange(1, lastCol).setValue('designation');
    }
  } catch (e) { }
  EMP_SHEET_CACHE_ = sheet;
  return sheet;
}

function validateDesignation_(designation) {
  const d = String(designation || '').trim();
  if (d.length < 2) return 'Enter your clear designation.';
  if (d.length > 80) return 'Designation is too long.';
  return null;
}

function readEmployees_() {
  const sheet = employeesSheet_();
  const last = sheet.getLastRow();
  if (last < 2) return [];
  const values = sheet.getRange(2, 1, last - 1, EMP_HEADERS.length).getValues();
  return values.map(function (r, i) {
    const o = { row: i + 2 };
    EMP_HEADERS.forEach(function (h, j) { o[h] = r[j]; });
    o.employee_id = normalizeId_(o.employee_id);
    o.must_change_key = String(o.must_change_key).toUpperCase() === 'TRUE';
    o.failed_attempts = Number(o.failed_attempts || 0) || 0;
    return o;
  }).filter(function (o) { return o.employee_id; });
}

function findEmployee_(employeeId) {
  const id = normalizeId_(employeeId);
  const found = readEmployees_().filter(function (o) { return o.employee_id === id; });
  return found.length ? found[0] : null;
}

function writeEmployee_(emp) {
  const sheet = employeesSheet_();
  const row = EMP_HEADERS.map(function (h) {
    if (h === 'must_change_key') return emp.must_change_key ? 'TRUE' : 'FALSE';
    const v = emp[h] === undefined || emp[h] === null ? '' : emp[h];
    // Sheets coerces all-digit text to numbers (employee ID
    // 0042 becomes 42), which breaks ID matching and key
    // hashes. A leading apostrophe keeps the cell as text.
    if (typeof v === 'string' && /^[0-9]+$/.test(v)) return "'" + v;
    return v;
  });
  if (emp.row && emp.row >= 2) {
    sheet.getRange(emp.row, 1, 1, EMP_HEADERS.length).setValues([row]);
  } else {
    sheet.appendRow(row);
    emp.row = sheet.getLastRow();
  }
  return emp;
}

function normalizeId_(v) {
  return String(v || '').trim().replace(/^'/, '').toUpperCase();
}

function normalizeMobile_(v) {
  const digits = String(v || '').replace(/\D/g, '');
  return digits.length > 10 && digits.indexOf('91') === 0 ? digits.slice(2) : digits;
}

function validateDetails_(name, employeeId, mobile, key, checkKey) {
  if (String(name || '').trim().length < 2) return 'Enter your full name.';
  const id = normalizeId_(employeeId);
  if (id.length < 3 || id.length > 30 || !/^[A-Z0-9_-]+$/.test(id)) return 'Enter a valid employee ID.';
  const mob = normalizeMobile_(mobile);
  if (mob.length < 10 || mob.length > 15) return 'Enter a valid mobile number.';
  if (checkKey) {
    const min = settings_().keyMinLength;
    if (!key || String(key).length < min) return 'Key needs at least ' + min + ' characters.';
    if (String(key).length > 128) return 'Key is too long.';
  }
  return null;
}

function hashKey_(salt, employeeId, key) {
  const bytes = Utilities.computeDigest(
    Utilities.DigestAlgorithm.SHA_256,
    salt + '|' + normalizeId_(employeeId) + '|' + String(key || ''),
    Utilities.Charset.UTF_8,
  );
  return bytes.map(function (b) {
    const v = (b + 256) % 256;
    return (v < 16 ? '0' : '') + v.toString(16);
  }).join('');
}

function setKey_(emp, key, mustChange) {
  emp.key_salt = Utilities.getUuid().replace(/-/g, '');
  emp.key_hash = hashKey_(emp.key_salt, emp.employee_id, key);
  emp.must_change_key = !!mustChange;
  emp.failed_attempts = 0;
  emp.locked_until = '';
  emp.updated_at = new Date();
}

function verifyKey_(emp, key) {
  const now = new Date();
  if (emp.locked_until && new Date(emp.locked_until) > now) {
    return 'Too many wrong keys. Try again later or ask an admin.';
  }
  if (hashKey_(String(emp.key_salt || ''), emp.employee_id, key) === String(emp.key_hash || '')) {
    if (emp.failed_attempts) {
      emp.failed_attempts = 0;
      emp.locked_until = '';
      writeEmployee_(emp);
    }
    return null;
  }
  emp.failed_attempts = (Number(emp.failed_attempts || 0) || 0) + 1;
  if (emp.failed_attempts >= 5) {
    emp.locked_until = new Date(now.getTime() + 15 * 60 * 1000);
    emp.failed_attempts = 0;
  }
  writeEmployee_(emp);
  return 'Wrong employee ID or key.';
}

function authEmployee_(req) {
  const emp = findEmployee_(req.employeeId);
  if (!emp) return { error: fail_('AUTH', 'Wrong employee ID or key.') };
  if (String(emp.status || 'ACTIVE').toUpperCase() !== 'ACTIVE') {
    return { error: fail_('AUTH', 'This account is disabled. Ask an admin.') };
  }
  const keyError = verifyKey_(emp, req.key);
  if (keyError) return { error: fail_('AUTH', keyError) };
  return { emp: emp };
}

function requireAdmin_(req) {
  const auth = authEmployee_(req);
  if (auth.error) throw new Error(auth.error.message);
  if (String(auth.emp.role || '').toUpperCase() !== 'ADMIN') {
    throw new Error('Admin access required.');
  }
  return auth.emp;
}

function session_(emp) {
  const s = settings_();
  return {
    employeeId: emp.employee_id,
    name: String(emp.name || ''),
    mobile: String(emp.mobile || ''),
    designation: String(emp.designation || ''),
    role: String(emp.role || 'EMPLOYEE').toUpperCase(),
    sheetUrl: s.directSheetAccess ? String(emp.sheet_url || '') : '',
    mustChangeKey: !!emp.must_change_key,
  };
}

function okSession_(emp) {
  return { status: 'ok', session: session_(emp), settings: publicSettings_() };
}

function reportSheet_(sheetId) {
  const ss = SpreadsheetApp.openById(String(sheetId));
  const sheets = ss.getSheets();
  if (!sheets.length) throw new Error('Spreadsheet has no sheets');
  for (let i = 0; i < sheets.length; i++) {
    try {
      const head = sheets[i].getRange(2, 1, 1, 8).getValues()[0];
      if (String(head[0]).trim() === 'TASK' && String(head[7]).trim() === 'NOTES') return sheets[i];
    } catch (e) { }
  }
  return sheets[0];
}

function applySharing_(emp) {
  const saiSheet = PropertiesService.getScriptProperties().getProperty(SAI_SHEET_PROP);
  if (saiSheet && String(emp.sheet_id) === String(saiSheet)) return; // owner's ReportBuddy sheet stays private
  const file = DriveApp.getFileById(String(emp.sheet_id));
  if (settings_().directSheetAccess) {
    file.setSharing(DriveApp.Access.ANYONE_WITH_LINK, DriveApp.Permission.EDIT);
  } else {
    file.setSharing(DriveApp.Access.PRIVATE, DriveApp.Permission.NONE);
  }
}

function createEmployeeSheet_(emp) {
  const props = PropertiesService.getScriptProperties();
  const folderId = props.getProperty(FOLDER_PROP);
  const name = 'Report Tashvika - ' + emp.name + ' - ' + emp.employee_id;
  const templateId = props.getProperty(SAI_SHEET_PROP);
  let ss = null;
  if (templateId) {
    // Clone the owner's sheet exactly — logo, company name,
    // title, headers, colours and every formatting rule — then
    // clear only the data rows. The clone never carries the
    // owner's report rows into an employee file.
    try {
      const folder = folderId ? DriveApp.getFolderById(folderId) : DriveApp.getRootFolder();
      const copy = DriveApp.getFileById(templateId).makeCopy(name, folder);
      ss = SpreadsheetApp.openById(copy.getId());
      const sheet = reportSheet_(ss.getId());
      const last = sheet.getLastRow();
      if (last > 2) {
        const range = sheet.getRange(3, 1, last - 2, 8);
        range.getMergedRanges().forEach(function (m) { m.breakApart(); });
        // Clear content AND formatting/validations: clearing
        // content alone leaves coloured dropdown cells and
        // marker fills on empty rows (visible glitch).
        range.clear();
        try { range.setDataValidation(null); } catch (e) { }
      }
    } catch (e) {
      ss = null;
    }
  }
  if (!ss) {
    ss = SpreadsheetApp.create(name);
    if (folderId) DriveApp.getFileById(ss.getId()).moveTo(DriveApp.getFolderById(folderId));
    const sheet = ss.getSheets()[0].setName('Weekly Report');
    pushToSheet_(sheet, { rows: [['To-do List'], REPORT_HEADERS], markers: [], specialMarkers: [] });
  }
  emp.sheet_id = ss.getId();
  emp.sheet_url = ss.getUrl();
  applySharing_(emp);
  return emp;
}

function newEmployee_(name, employeeId, mobile, designation, key, role, mustChange) {
  const emp = {
    employee_id: normalizeId_(employeeId),
    name: String(name || '').trim(),
    mobile: normalizeMobile_(mobile),
    role: String(role || 'EMPLOYEE').toUpperCase() === 'ADMIN' ? 'ADMIN' : 'EMPLOYEE',
    status: 'ACTIVE',
    designation: String(designation || '').trim(),
    sheet_id: '',
    sheet_url: '',
    created_at: new Date(),
    updated_at: new Date(),
    last_sync_at: '',
    failed_attempts: 0,
    locked_until: '',
  };
  setKey_(emp, key, mustChange);
  return emp;
}

// ============================== account actions ==============================

function signup_(req) {
  if (!settings_().openSignup) return fail_('SIGNUP_CLOSED', 'Signup is closed. Ask an admin to add you.');
  const invalid = validateDetails_(req.name, req.employeeId, req.mobile, req.key, true);
  if (invalid) return fail_('BAD_REQUEST', invalid);
  if (findEmployee_(req.employeeId)) return fail_('EXISTS', 'Employee ID already exists. Log in or ask an admin.');
  const dInvalid = validateDesignation_(req.designation);
  if (dInvalid) return fail_('BAD_REQUEST', dInvalid);
  const emp = createEmployeeSheet_(newEmployee_(req.name, req.employeeId, req.mobile, req.designation, req.key, 'EMPLOYEE', false));
  writeEmployee_(emp);
  log_(emp.employee_id, 'signup', emp.employee_id, 'Account created');
  return okSession_(emp);
}

function login_(req) {
  const auth = authEmployee_(req);
  if (auth.error) return auth.error;
  auth.emp.last_sync_at = new Date();
  writeEmployee_(auth.emp);
  return okSession_(auth.emp);
}

function adminSetup_(req) {
  const admins = readEmployees_().filter(function (o) { return String(o.role).toUpperCase() === 'ADMIN'; });
  if (admins.length) return fail_('EXISTS', 'Admin setup is already complete. Log in as admin.');
  const expected = PropertiesService.getScriptProperties().getProperty(SETUP_CODE_PROP);
  if (!expected || String(req.setupCode || '').trim() !== expected) {
    return fail_('AUTH', 'Wrong admin setup code.');
  }
  const invalid = validateDetails_(req.name, req.employeeId, req.mobile, req.key, true);
  if (invalid) return fail_('BAD_REQUEST', invalid);
  if (findEmployee_(req.employeeId)) return fail_('EXISTS', 'Employee ID already exists.');
  const emp = newEmployee_(req.name, req.employeeId, req.mobile, req.designation || 'Admin', req.key, 'ADMIN', false);
  const saiSheet = PropertiesService.getScriptProperties().getProperty(SAI_SHEET_PROP);
  if (saiSheet) {
    emp.sheet_id = saiSheet;
    emp.sheet_url = SpreadsheetApp.openById(saiSheet).getUrl();
  } else {
    createEmployeeSheet_(emp);
  }
  writeEmployee_(emp);
  log_(emp.employee_id, 'adminSetup', emp.employee_id, 'First admin created');
  return okSession_(emp);
}

function changeKey_(req) {
  const auth = authEmployee_(req);
  if (auth.error) return auth.error;
  const invalid = validateDetails_(auth.emp.name, auth.emp.employee_id, auth.emp.mobile, req.newKey, true);
  if (invalid) return fail_('BAD_REQUEST', invalid);
  if (String(req.newKey) === String(req.key)) return fail_('BAD_REQUEST', 'New key must be different.');
  setKey_(auth.emp, req.newKey, false);
  writeEmployee_(auth.emp);
  log_(auth.emp.employee_id, 'changeKey', auth.emp.employee_id, 'Key changed');
  return okSession_(auth.emp);
}

function readyEmployee_(req) {
  const auth = authEmployee_(req);
  if (auth.error) return auth;
  if (auth.emp.must_change_key) {
    return { error: fail_('MUST_CHANGE_KEY', 'Set your own key first.') };
  }
  return auth;
}

function pullAction_(req) {
  const auth = readyEmployee_(req);
  if (auth.error) return auth.error;
  const rows = pullFromSheet_(reportSheet_(auth.emp.sheet_id));
  // Throttle the last-sync write: writing the registry row on
  // every pull is slow and contends with other requests.
  const lastSync = auth.emp.last_sync_at ? new Date(auth.emp.last_sync_at).getTime() : 0;
  if (Date.now() - lastSync > 10 * 60 * 1000) {
    auth.emp.last_sync_at = new Date();
    writeEmployee_(auth.emp);
  }
  const out = okSession_(auth.emp);
  out.rows = rows;
  return out;
}

function pushAction_(req) {
  const auth = readyEmployee_(req);
  if (auth.error) return auth.error;
  if (!Array.isArray(req.rows)) return fail_('BAD_REQUEST', 'rows must be an array');
  const pushed = pushToSheet_(reportSheet_(auth.emp.sheet_id), req);
  auth.emp.last_sync_at = new Date();
  writeEmployee_(auth.emp);
  const out = okSession_(auth.emp);
  out.rowsWritten = pushed.rowsWritten;
  return out;
}

function exportAction_(req) {
  const auth = readyEmployee_(req);
  if (auth.error) return auth.error;
  return exportSheet_(auth.emp.sheet_id);
}

// ============================== admin actions ==============================

function adminState_(actor) {
  const employees = readEmployees_().map(function (o) {
    return {
      employeeId: o.employee_id,
      designation: String(o.designation || ''),
      name: String(o.name || ''),
      mobile: String(o.mobile || ''),
      role: String(o.role || 'EMPLOYEE').toUpperCase(),
      status: String(o.status || 'ACTIVE').toUpperCase(),
      sheetUrl: String(o.sheet_url || ''),
      mustChangeKey: !!o.must_change_key,
      lastSyncAt: o.last_sync_at ? Utilities.formatDate(new Date(o.last_sync_at), Session.getScriptTimeZone(), 'd MMM yyyy, h:mm a') : '',
    };
  });
  return { status: 'ok', session: session_(actor), settings: publicSettings_(), employees: employees };
}

function adminCreateEmployee_(req) {
  const actor = requireAdmin_(req);
  const invalid = validateDetails_(req.name, req.newEmployeeId, req.mobile, req.tempKey, true);
  if (invalid) return fail_('BAD_REQUEST', invalid);
  if (findEmployee_(req.newEmployeeId)) return fail_('EXISTS', 'Employee ID already exists.');
  const emp = createEmployeeSheet_(newEmployee_(req.name, req.newEmployeeId, req.mobile, req.designation, req.tempKey, req.role, true));
  writeEmployee_(emp);
  log_(actor.employee_id, 'adminCreateEmployee', emp.employee_id, 'Role ' + emp.role);
  return adminState_(actor);
}

function activeAdminCount_() {
  return readEmployees_().filter(function (o) {
    return String(o.role).toUpperCase() === 'ADMIN' && String(o.status).toUpperCase() === 'ACTIVE';
  }).length;
}

function adminUpdateEmployee_(req) {
  const actor = requireAdmin_(req);
  const target = findEmployee_(req.targetEmployeeId);
  if (!target) return fail_('NOT_FOUND', 'Employee not found.');
  const invalid = validateDetails_(req.name, target.employee_id, req.mobile, '', false);
  if (invalid) return fail_('BAD_REQUEST', invalid);
  const nextRole = String(req.role || 'EMPLOYEE').toUpperCase() === 'ADMIN' ? 'ADMIN' : 'EMPLOYEE';
  const nextStatus = String(req.status || 'ACTIVE').toUpperCase() === 'DISABLED' ? 'DISABLED' : 'ACTIVE';
  const wasActiveAdmin = String(target.role).toUpperCase() === 'ADMIN' && String(target.status).toUpperCase() === 'ACTIVE';
  const staysActiveAdmin = nextRole === 'ADMIN' && nextStatus === 'ACTIVE';
  if (wasActiveAdmin && !staysActiveAdmin && activeAdminCount_() <= 1) {
    return fail_('BAD_REQUEST', 'Keep at least one active admin.');
  }
  if (target.employee_id === actor.employee_id && nextStatus === 'DISABLED') {
    return fail_('BAD_REQUEST', 'You cannot disable your own admin account.');
  }
  target.name = String(req.name || '').trim();
  if (req.designation !== undefined) target.designation = String(req.designation || '').trim();
  target.mobile = normalizeMobile_(req.mobile);
  target.role = nextRole;
  target.status = nextStatus;
  target.updated_at = new Date();
  writeEmployee_(target);
  log_(actor.employee_id, 'adminUpdateEmployee', target.employee_id, nextRole + ' / ' + nextStatus);
  return adminState_(actor);
}

function adminResetKey_(req) {
  const actor = requireAdmin_(req);
  const target = findEmployee_(req.targetEmployeeId);
  if (!target) return fail_('NOT_FOUND', 'Employee not found.');
  const invalid = validateDetails_(target.name, target.employee_id, target.mobile, req.tempKey, true);
  if (invalid) return fail_('BAD_REQUEST', invalid);
  setKey_(target, req.tempKey, true);
  writeEmployee_(target);
  log_(actor.employee_id, 'adminResetKey', target.employee_id, 'Temporary key set');
  return adminState_(actor);
}

function adminSetSettings_(req) {
  const actor = requireAdmin_(req);
  const keyMin = Math.min(64, Math.max(4, Number(req.keyMinLength || 8) || 8));
  setSettings_(!!req.openSignup, !!req.directSheetAccess, keyMin);
  readEmployees_().forEach(function (emp) {
    if (emp.sheet_id) {
      try { applySharing_(emp); } catch (e) { }
    }
  });
  log_(actor.employee_id, 'adminSetSettings', '', 'Signup ' + (!!req.openSignup) + ', direct ' + (!!req.directSheetAccess) + ', keyMin ' + keyMin);
  return adminState_(actor);
}

// ============================== sheet pull / push ==============================

function pullFromSheet_(sheet) {
  const lastRow = sheet.getLastRow();
  if (lastRow < 1) return [];
  const values = sheet.getRange(1, 1, lastRow, 8).getValues();
  // Real date cells would serialise to UTC ISO strings (a midnight
  // becomes the previous UTC day) and the app misread them one day
  // early — send dates as plain d/M/yyyy text instead, formatted in
  // the SHEET's own timezone (which is not Asia/Kolkata on this file).
  const tz = sheet.getParent().getSpreadsheetTimeZone();
  const rows = values.map(function (row) {
    return row.map(function (cell) {
      if (cell instanceof Date) {
        return Utilities.formatDate(cell, tz, 'd/M/yyyy');
      }
      return cell;
    });
  });
  return rows;
}


function pushToSheet_(sheet, req) {
  const rows = req.rows;
  const markers = {};
  const specialMarkers = {};
  (req.markers || []).forEach(function (r) { markers[Number(r)] = true; });
  (req.specialMarkers || []).forEach(function (r) { specialMarkers[Number(r)] = true; });

  // Dropdown validation (v1.0.6): in his template the Priority and
  // Status cells are option-selected dropdowns with a colour
  // pattern, not plain text. Capture the rules from the first data
  // row BEFORE the clear below wipes them, and re-apply them to
  // every task row after the write, so app-filled rows look exactly
  // like hand-filled ones. Fall back to freshly built list rules
  // when the sheet has none yet.
  let valPriority = null, valStatus = null, valPercent = null;
  try {
    valPriority = sheet.getRange(3, 2).getDataValidation();
    valStatus = sheet.getRange(3, 3).getDataValidation();
    valPercent = sheet.getRange(3, 6).getDataValidation();
  } catch (e) { }
  if (!valPriority) {
    valPriority = SpreadsheetApp.newDataValidation()
      .requireValueInList(['Low', 'Normal', 'High'], true)
      .setAllowInvalid(true).build();
  }
  if (!valStatus) {
    valStatus = SpreadsheetApp.newDataValidation()
      .requireValueInList(['Not Started', 'In Progress', 'Deferred', 'Complete'], true)
      .setAllowInvalid(true).build();
  }
  if (!valPercent) {
    // His template's % list is "0%,25%,50%,75%,100%" — the cells
    // hold decimals (0.75) and the list matches the FORMATTED text.
    valPercent = SpreadsheetApp.newDataValidation()
      .requireValueInList(['0%', '25%', '50%', '75%', '100%'], true)
      .setAllowInvalid(true).build();
  }
  // (Conditional formatting is no longer captured/re-applied —
  // v8 sets one deterministic cloned set after the write, below.)

  // Stable fix (v1.0.21): build and validate every row BEFORE
  // touching the sheet — a bad request can never leave the sheet
  // blank or half-written. An empty push changes nothing.
  if (!Array.isArray(rows)) throw new Error('Missing rows');
  if (rows.length === 0) return { status: 'ok', rowsWritten: 0 };
  rows.forEach(function (r) {
    if (!Array.isArray(r)) throw new Error('Bad row in push');
  });
  Object.keys(markers).forEach(function (r) {
    if (Number(r) < 3 || Number(r) > rows.length) throw new Error('Bad marker row');
  });

  // Pad every row to 8 cells and write in one call. Columns D and E
  // become REAL Date objects (his template cells hold real dates
  // formatted d/m/yyyy, not text), built as midnights in the SHEET's
  // own timezone — a midnight built in any other timezone renders
  // one day early in this sheet. Column G is forced blank here as
  // well as in the app, so nothing can ever land in it.
  const tz = sheet.getParent().getSpreadsheetTimeZone();
  const padded = rows.map(function (r, idx) {
    const out = [];
    for (let i = 0; i < 8; i++) out.push(r[i] === undefined || r[i] === null ? '' : r[i]);
    out[6] = '';
    if (idx >= 2) { // data rows only (row 1 = title, row 2 = headers)
      out[3] = dateCell_(out[3], tz);
      out[4] = dateCell_(out[4], tz);
    }
    return out;
  });

  // Start clean: unmerge everything, clear content + formatting.
  // NOTE: getMergedRanges() exists only on Range, not on Sheet —
  // breakApart() on the full grid range unmerges everything at once.
  sheet.getRange(1, 1, sheet.getMaxRows(), sheet.getMaxColumns()).breakApart();
  sheet.clear();
  sheet.getRange(1, 1, padded.length, 8).setValues(padded);

  // Title row: merged + bold.
  sheet.getRange(1, 1, 1, 8).merge().setFontWeight('bold');

  // Header row: bold.
  if (padded.length >= 2) sheet.getRange(2, 1, 1, 8).setFontWeight('bold');

  // Column formats, re-applied on every push (sheet.clear() above
  // wipes them): D/E real dates as d/m/yyyy, F percent as 0%.
  // Column G is deliberately NOT formatted or filled.
  if (padded.length > 2) {
    sheet.getRange(3, 4, padded.length - 2, 2).setNumberFormat('d/m/yyyy');
    sheet.getRange(3, 6, padded.length - 2, 1).setNumberFormat('0%');
  }

  // ---- Template formatting, cloned from his Employee Excel file:
  // Times New Roman everywhere (title included, by his standing
  // order), #3F3F3F text, thin borders on every cell, text wrapped
  // and vertically centred; title big and bold; Priority bold;
  // TASK/NOTES left-aligned, Priority/Status/dates centred, %
  // right-aligned, matching the file's cell alignments.
  const lastRow = padded.length;
  const all = sheet.getRange(1, 1, lastRow, 8);
  all.setFontFamily('Times New Roman')
    .setFontSize(12)
    .setFontColor(SHEET_FONT_COLOR)
    .setVerticalAlignment('middle')
    .setWrap(true)
    .setBorder(true, true, true, true, true, true, '#000000', SpreadsheetApp.BorderStyle.SOLID);
  const widths = [276, 175, 194, 160, 153, 167, 29, 324]; // template column widths A..H, px
  widths.forEach(function (w, i) { sheet.setColumnWidth(i + 1, w); });
  sheet.getRange(1, 1, 1, 8).setFontSize(38).setFontWeight('bold');
  if (lastRow >= 2) {
    sheet.getRange(2, 1, 1, 1).setHorizontalAlignment('left');
    sheet.getRange(2, 2, 1, 4).setHorizontalAlignment('center');
    sheet.getRange(2, 6, 1, 1).setHorizontalAlignment('right');
    sheet.getRange(2, 7, 1, 2).setHorizontalAlignment('center');
  }
  if (lastRow > 2) {
    const n = lastRow - 2;
    sheet.getRange(3, 1, n, 1).setHorizontalAlignment('left');
    sheet.getRange(3, 2, n, 4).setHorizontalAlignment('center');
    sheet.getRange(3, 6, n, 1).setHorizontalAlignment('right');
    sheet.getRange(3, 7, n, 1).setHorizontalAlignment('center');
    sheet.getRange(3, 8, n, 1).setHorizontalAlignment('left');
    sheet.getRange(3, 2, n, 1).setFontWeight('bold');
  }
  try { sheet.autoResizeRows(1, lastRow); } catch (e) { }

  // Re-apply the dropdown rules to every task row (marker rows are
  // merged separators and get none), so Priority, Status and %
  // stay option-selected dropdowns like the hand-filled rows.
  if (lastRow > 2) {
    for (let r = 3; r <= lastRow; r++) {
      if (markers[r]) continue;
      sheet.getRange(r, 2).setDataValidation(valPriority);
      sheet.getRange(r, 3).setDataValidation(valStatus);
      sheet.getRange(r, 6).setDataValidation(valPercent);
    }
  }

  // Colour rules (v9/v10): set the deterministic cloned set on
  // every push — Priority colours from his Excel file's visible
  // rule outcome, Status colours from the same Excel
  // Good/Neutral/Bad/grey palette, and a Special-row rule — so
  // the colours can never be wiped by a clear again and no stray
  // leftover rule can linger. If the Special formula rule is
  // rejected, fall back to the Priority/Status set rather than
  // losing all rules.
  try {
    sheet.setConditionalFormatRules(sheetColourRules_(sheet, lastRow, true));
  } catch (e) {
    try { sheet.setConditionalFormatRules(sheetColourRules_(sheet, lastRow, false)); } catch (e2) { }
  }

  // Direct Priority/Status fills as well (v10): the conditional
  // rules keep Sheet-side dropdown edits coloured, and these
  // fills make the pushed values show their colours immediately
  // in every Sheets client.
  if (lastRow > 2) {
    for (let r = 3; r <= lastRow; r++) {
      if (markers[r]) continue;
      const p = priorityStyle_(String(padded[r - 1][1] || '').trim());
      if (p) sheet.getRange(r, 2).setBackground(p[0]).setFontColor(p[1]);
      const s = statusStyle_(String(padded[r - 1][2] || '').trim());
      if (s) sheet.getRange(r, 3).setBackground(s[0]).setFontColor(s[1]);
    }
  }

  // Marker rows: merged and centred. Special rows are light
  // orange; Sundays/holidays keep the Excel file's yellow. The
  // label itself is also checked, so a Special row stays orange
  // even if the app's specialMarkers list ever misses it, and a
  // v1.0.19 "Special:" label is rewritten to matter-only text.
  Object.keys(markers).forEach(function (r) {
    const row = Number(r);
    if (row < 1 || row > padded.length) return;
    const label = String(padded[row - 1][0] || '');
    const normalized = normalizedSpecialLabel_(label);
    if (normalized !== label) sheet.getRange(row, 1).setValue(normalized);
    const isSpecial = specialMarkers[row] || isSpecialMarkerLabel_(label);
    sheet.getRange(row, 1, 1, 8).merge()
      .setBackground(isSpecial ? SPECIAL_MARKER_FILL : MARKER_FILL)
      .setFontWeight('normal')
      .setHorizontalAlignment('center');
  });

  return { status: 'ok', rowsWritten: padded.length };
}


function exportSheet_(sheetId) {
  const id = String(sheetId);
  const url = 'https://docs.google.com/spreadsheets/d/' + id + '/export?format=xlsx';
  const resp = UrlFetchApp.fetch(url, {
    headers: { Authorization: 'Bearer ' + ScriptApp.getOAuthToken() },
    muteHttpExceptions: true,
  });
  if (resp.getResponseCode() !== 200) {
    return { status: 'error', code: 'SERVER', message: 'Sheet export failed: HTTP ' + resp.getResponseCode() };
  }
  return {
    status: 'ok',
    filename: 'Weekly_Report.xlsx',
    base64: Utilities.base64Encode(resp.getBlob().getBytes()),
  };
}


function sheetColourRules_(sheet, lastRow, includeSpecial) {
  if (lastRow < 3) return [];
  const n = lastRow - 2;
  const rules = [];

  if (includeSpecial) {
    rules.push(
      SpreadsheetApp.newConditionalFormatRule()
        .whenFormulaSatisfied('=AND(REGEXMATCH($A3,"^[0-9]{1,2}-[0-9]{1,2}-[0-9]{4}[ ]*\\("),NOT(REGEXMATCH($A3,"\\([ ]*Holiday:")),NOT(REGEXMATCH($A3,"\\([ ]*Second Saturday[ ]*\\)")))')
        .setBackground(SPECIAL_MARKER_FILL)
        .setFontColor(SHEET_FONT_COLOR)
        .setRanges([sheet.getRange(3, 1, n, 8)])
        .build(),
    );
  }

  const priorityBand = sheet.getRange(3, 2, n, 1);
  [
    ['High', '#FFC7CE', '#9C0006'],
    ['Normal', '#C6EFCE', '#006100'],
    ['Low', '#C6EFCE', '#006100'],
  ].forEach(function (p) {
    rules.push(
      SpreadsheetApp.newConditionalFormatRule()
        .whenTextEqualTo(p[0])
        .setBackground(p[1])
        .setFontColor(p[2])
        .setRanges([priorityBand])
        .build(),
    );
  });

  const statusBand = sheet.getRange(3, 3, n, 1);
  [
    ['Complete', '#C6EFCE', '#006100'],
    ['In Progress', '#FFEB9C', '#9C5700'],
    ['Deferred', '#FFC7CE', '#9C0006'],
    ['Not Started', '#F2F2F2', '#3F3F3F'],
  ].forEach(function (p) {
    rules.push(
      SpreadsheetApp.newConditionalFormatRule()
        .whenTextEqualTo(p[0])
        .setBackground(p[1])
        .setFontColor(p[2])
        .setRanges([statusBand])
        .build(),
    );
  });

  return rules;
}

/** Priority cell colours: the Employee Excel file's visible outcome. */
function priorityStyle_(value) {
  switch (value) {
    case 'High': return ['#FFC7CE', '#9C0006'];
    case 'Normal': return ['#C6EFCE', '#006100'];
    case 'Low': return ['#C6EFCE', '#006100'];
    default: return null;
  }
}

/** Status cell colours: the same Excel Good/Neutral/Bad/grey palette. */
function statusStyle_(value) {
  switch (value) {
    case 'Complete': return ['#C6EFCE', '#006100'];
    case 'In Progress': return ['#FFEB9C', '#9C5700'];
    case 'Deferred': return ['#FFC7CE', '#9C0006'];
    case 'Not Started': return ['#F2F2F2', '#3F3F3F'];
    default: return null;
  }
}

/**
 * True for a Special day label: a dated bracket label with no
 * Holiday: prefix. The v1.0.19 "Special:" form also counts.
 */
function isSpecialMarkerLabel_(label) {
  const s = String(label || '').trim();
  if (/^SUNDAY\b/i.test(s)) return false;
  const m = s.match(/^\d{1,2}-\d{1,2}-\d{4}\s*\(\s*(.+?)\s*\)$/);
  if (!m) return false;
  const inner = m[1].trim();
  if (/^Holiday:/i.test(inner)) return false;
  if (/^Second Saturday$/i.test(inner)) return false;
  return inner.length > 0;
}

/** Rewrite a v1.0.19 "Special:" label to matter-only text. */
function normalizedSpecialLabel_(label) {
  const s = String(label || '').trim();
  const m = s.match(/^(\d{1,2}-\d{1,2}-\d{4})\s*\(\s*Special:\s*(.+?)\s*\)$/i);
  if (!m) return label;
  return m[1] + '( ' + m[2].trim() + ' )';
}


function dateCell_(v, tz) {
  if (v instanceof Date) return v;
  if (typeof v !== 'string') return v;
  const s = v.trim();
  const m = s.match(/^(\d{1,2})\/(\d{1,2})\/(\d{4})$/);
  if (!m) return v;
  // Midnight in the SHEET's timezone — `new Date(y, m, d)` uses the
  // script project's timezone, and on this sheet that rendered every
  // written date one day early (found in the 22 Nov 2026 repair).
  try {
    return Utilities.parseDate(s, tz, 'd/M/yyyy');
  } catch (e) {
    return new Date(Number(m[3]), Number(m[2]) - 1, Number(m[1]));
  }
}
