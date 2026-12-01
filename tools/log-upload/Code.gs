/**
 * SubiDash Light — Google Apps Script log receiver, v1
 * Request: POST raw Base64(GZIP(UTF-8 log text))
 * Query:   ?id=XXXXXXXX&key=<32 lowercase hex chars>
 * Response text: ok | bad id | bad size | bad base64 | not gzip | id limit | day limit | storage limit | error
 *
 * Deploy as Web App: Execute as Me; access Anyone. Use a dedicated Google account.
 * Add Advanced Google service: Drive API (v3).
 */
var ROOT_FOLDER_NAME = 'SubiDash Light logs';
var MAX_BASE64_CHARS = 5 * 1024 * 1024;
var MAX_FILES_PER_BUCKET = 20;
var MAX_VERIFIED_PER_DAY = 200;
var MAX_OTHER_PER_DAY = 100;
var MAX_PER_ID_PER_6H = 30; // CacheService maximum TTL is 6 hours; this is deliberately a rolling cache guard, not a strict daily quota.
var MAX_DEVICE_FOLDERS = 500;
var KEEP_DAYS = 30;
var UNVERIFIED_FOLDER = 'unverified';
var ID_PATTERN = /^[2-9A-HJ-NP-Z]{8}$/; // DeviceId alphabet: excludes 0, O, 1, I.
var KEY_PATTERN = /^[0-9a-f]{32}$/;
var HASH_PATTERN = /^[0-9a-f]{64}$/;

function doGet() {
  return output_('SubiDash Light log receiver');
}

function doPost(e) {
  var lock;
  try {
    var params = (e && e.parameter) || {};
    var id = String(params.id || '');
    if (!ID_PATTERN.test(id)) return output_('bad id');

    var body = e && e.postData ? String(e.postData.contents || '') : '';
    body = body.replace(/\s+/g, '');
    if (!body || body.length > MAX_BASE64_CHARS) return output_('bad size');
    // Reject non-Base64 characters before decoding; Apps Script's decoder may otherwise be permissive.
    if (!/^(?:[A-Za-z0-9+/]{4})*(?:[A-Za-z0-9+/]{2}==|[A-Za-z0-9+/]{3}=)?$/.test(body)) return output_('bad base64');

    var bytes = Utilities.base64Decode(body);
    if (bytes.length < 2 || (bytes[0] & 255) !== 0x1f || (bytes[1] & 255) !== 0x8b) return output_('not gzip');

    var key = String(params.key || '');
    var keyHash = KEY_PATTERN.test(key) ? sha256_(key) : '';

    lock = LockService.getScriptLock();
    lock.waitLock(20000);
    var root = getRootFolder_();
    var deviceFolder = findFolder_(root, id);
    var ownerHash = deviceFolder ? getOwnerHash_(deviceFolder) : '';
    var verified = !!keyHash && !!ownerHash && keyHash === ownerHash;

    if (!withinIdLimit_(id)) return output_('id limit');
    if (!withinDailyLimit_(verified)) return output_('day limit');
    if (!deviceFolder && countDeviceFolders_(root) >= MAX_DEVICE_FOLDERS) return output_('storage limit');

    if (!deviceFolder) deviceFolder = root.createFolder(id);
    var targetFolder = deviceFolder;
    if (!verified) {
      if (keyHash && !ownerHash) {
        // First valid key claims this ECUID. This is a trust-on-first-use model, not proof of vehicle ownership.
        deviceFolder.setDescription(keyHash);
      } else {
        targetFolder = findFolder_(deviceFolder, UNVERIFIED_FOLDER) || deviceFolder.createFolder(UNVERIFIED_FOLDER);
      }
    }

    var stamp = Utilities.formatDate(new Date(), 'UTC', 'yyyy-MM-dd_HH-mm-ss');
    var tag = keyHash ? keyHash.substring(0, 8) : 'no-key';
    var fileName = 'log-' + stamp + '-' + tag + '.txt.gz';
    targetFolder.createFile(Utilities.newBlob(bytes, 'application/gzip', fileName));
    keepNewest_(targetFolder);
    incrementIdCount_(id);
    incrementDailyCount_(verified);
    return output_('ok');
  } catch (err) {
    console.error(err && err.stack ? err.stack : err);
    return output_('error');
  } finally {
    if (lock) {
      try { lock.releaseLock(); } catch (ignored) {}
    }
  }
}

function output_(text) {
  return ContentService.createTextOutput(text).setMimeType(ContentService.MimeType.TEXT);
}

function sha256_(value) {
  var digest = Utilities.computeDigest(Utilities.DigestAlgorithm.SHA_256, value, Utilities.Charset.UTF_8);
  return digest.map(function (b) { return ('0' + (b & 255).toString(16)).slice(-2); }).join('');
}

function getRootFolder_() {
  var it = DriveApp.getFoldersByName(ROOT_FOLDER_NAME);
  return it.hasNext() ? it.next() : DriveApp.createFolder(ROOT_FOLDER_NAME);
}

function findFolder_(parent, name) {
  var it = parent.getFoldersByName(name);
  return it.hasNext() ? it.next() : null;
}

function getOwnerHash_(folder) {
  var description = folder.getDescription() || '';
  return HASH_PATTERN.test(description) ? description : '';
}

function countDeviceFolders_(root) {
  var it = root.getFolders(), count = 0;
  while (it.hasNext()) {
    var f = it.next();
    if (f.getName() !== 'system') count++;
  }
  return count;
}

function withinDailyLimit_(verified) {
  var props = PropertiesService.getScriptProperties();
  var day = Utilities.formatDate(new Date(), 'UTC', 'yyyy-MM-dd');
  var savedDay = props.getProperty('quotaDay');
  var verifiedCount = savedDay === day ? Number(props.getProperty('verifiedCount') || 0) : 0;
  var otherCount = savedDay === day ? Number(props.getProperty('otherCount') || 0) : 0;
  return verified ? verifiedCount < MAX_VERIFIED_PER_DAY : otherCount < MAX_OTHER_PER_DAY;
}

function incrementDailyCount_(verified) {
  var props = PropertiesService.getScriptProperties();
  var day = Utilities.formatDate(new Date(), 'UTC', 'yyyy-MM-dd');
  var sameDay = props.getProperty('quotaDay') === day;
  var verifiedCount = sameDay ? Number(props.getProperty('verifiedCount') || 0) : 0;
  var otherCount = sameDay ? Number(props.getProperty('otherCount') || 0) : 0;
  props.setProperties({
    quotaDay: day,
    verifiedCount: String(verified ? verifiedCount + 1 : verifiedCount),
    otherCount: String(verified ? otherCount : otherCount + 1)
  });
}

function idCacheKey_(id) {
  return 'id:' + Utilities.formatDate(new Date(), 'UTC', 'yyyy-MM-dd') + ':' + id;
}

function withinIdLimit_(id) {
  var n = Number(CacheService.getScriptCache().get(idCacheKey_(id)) || 0);
  return n < MAX_PER_ID_PER_6H;
}

function incrementIdCount_(id) {
  var cache = CacheService.getScriptCache();
  var key = idCacheKey_(id);
  var n = Number(cache.get(key) || 0);
  cache.put(key, String(n + 1), 21600);
}

function keepNewest_(folder) {
  var files = [], it = folder.getFiles();
  while (it.hasNext()) files.push(it.next());
  if (files.length <= MAX_FILES_PER_BUCKET) return;
  files.sort(function (a, b) { return a.getDateCreated().getTime() - b.getDateCreated().getTime(); });
  for (var i = 0; i < files.length - MAX_FILES_PER_BUCKET; i++) permanentlyDelete_(files[i]);
}

function permanentlyDelete_(file) {
  // Drive API advanced service must be enabled. If permanent deletion fails, move to trash as a fallback.
  try { Drive.Files.remove(file.getId()); }
  catch (err) { file.setTrashed(true); }
}

function cleanFolder_(folder, cutoff) {
  var it = folder.getFiles(), remaining = 0;
  while (it.hasNext()) {
    var file = it.next();
    if (file.getDateCreated().getTime() < cutoff) permanentlyDelete_(file);
    else remaining++;
  }
  return remaining;
}

function dailyCleanup() {
  var cutoff = Date.now() - KEEP_DAYS * 24 * 60 * 60 * 1000;
  var root = getRootFolder_();
  var folders = root.getFolders();
  while (folders.hasNext()) {
    var device = folders.next();
    if (device.getName() === 'system') continue;
    var remaining = cleanFolder_(device, cutoff);
    var unverified = findFolder_(device, UNVERIFIED_FOLDER);
    if (unverified) {
      var unverifiedRemaining = cleanFolder_(unverified, cutoff);
      if (unverifiedRemaining === 0) permanentlyDelete_(unverified);
      remaining += unverifiedRemaining;
    }
    // Keep registered ECUID folders so the ownership hash does not disappear when logs expire.
    if (remaining === 0 && !getOwnerHash_(device)) permanentlyDelete_(device);
  }
}

function installDailyCleanup() {
  // Only remove this project's existing dailyCleanup triggers; do not disturb unrelated triggers.
  ScriptApp.getProjectTriggers().forEach(function (trigger) {
    if (trigger.getHandlerFunction() === 'dailyCleanup') ScriptApp.deleteTrigger(trigger);
  });
  ScriptApp.newTrigger('dailyCleanup').timeBased().everyDays(1).create();
}
