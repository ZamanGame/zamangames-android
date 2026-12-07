// Sends ONE high priority FCM message to the zg_updates topic after a release is published, so every
// device gets the notification at the same second with the app closed.
//
// Supported payload shape (what ships): a notification + data message. Android draws the tray notification
// itself, so it appears even when our app process never runs. The data part (zg_open=update, code, name)
// still reaches the app when the user taps it. A data-only message is kept behind ZG_PUSH_MODE=data for
// comparison, but it is not the shipping shape: on the test device our own draw ran and nothing showed in
// the tray (message 6346444494332395836), while the notification shape did show (3939087064434250796).
//
// The Firebase service account JSON comes from the FCM_SERVICE_ACCOUNT GitHub secret (put there from the
// vault, never from the repo). With no secret set this script prints why and exits 0: builds without push
// stay green, they just do not announce.
'use strict';
const fs = require('fs');
const path = require('path');
const https = require('https');

const TOPIC = 'zg_updates';

function post(host, urlPath, body, headers) {
  return new Promise((resolve, reject) => {
    const req = https.request({ host, path: urlPath, method: 'POST', headers }, res => {
      let data = '';
      res.on('data', d => { data += d; });
      res.on('end', () => {
        if (res.statusCode >= 200 && res.statusCode < 300) resolve(data);
        else reject(new Error('HTTP ' + res.statusCode + ': ' + data.slice(0, 400)));
      });
    });
    req.on('error', reject);
    req.write(body);
    req.end();
  });
}

function version() {
  // Manual runs (workflow_dispatch) may announce a version that is already published, so the version can
  // be passed in. A normal release run passes nothing and the version comes from app/build.gradle.
  const envName = (process.env.ZG_PUSH_NAME || '').trim();
  const envCode = (process.env.ZG_PUSH_CODE || '').trim();
  if (envName && envCode) return { code: envCode, name: envName };
  const g = fs.readFileSync(path.join(__dirname, '..', 'app', 'build.gradle'), 'utf8');
  const code = (g.match(/versionCode\s+(\d+)/) || [])[1];
  const name = (g.match(/versionName\s+'([^']+)'/) || [])[1];
  if (!code || !name) throw new Error('cannot read version from app/build.gradle');
  return { code, name };
}

(async () => {
  const raw = (process.env.FCM_SERVICE_ACCOUNT || '').trim();
  if (!raw) { console.log('no FCM_SERVICE_ACCOUNT secret: push skipped'); return; }
  const sa = JSON.parse(raw);
  const { code, name } = version();

  const now = Math.floor(Date.now() / 1000);
  const b64 = o => Buffer.from(JSON.stringify(o)).toString('base64url');
  const unsigned = b64({ alg: 'RS256', typ: 'JWT' }) + '.' + b64({
    iss: sa.client_email,
    scope: 'https://www.googleapis.com/auth/firebase.messaging',
    aud: 'https://oauth2.googleapis.com/token',
    iat: now,
    exp: now + 3600
  });
  const jwt = unsigned + '.' + require('crypto').createSign('RSA-SHA256').update(unsigned).sign(sa.private_key, 'base64url');

  const tok = JSON.parse(await post('oauth2.googleapis.com', '/token',
    'grant_type=urn:ietf:params:oauth:grant-type:jwt-bearer&assertion=' + encodeURIComponent(jwt),
    { 'Content-Type': 'application/x-www-form-urlencoded', 'Content-Length': Buffer.byteLength('grant_type=urn:ietf:params:oauth:grant-type:jwt-bearer&assertion=' + encodeURIComponent(jwt)) }));

  // Data only: the app draws the notification itself, so the push and the periodic check look identical
  // (same small icon, colour, big text and two buttons). High priority wakes the app while it is closed.
  // A manual test (ZG_PUSH_TEST=1) carries test=1 so the app draws the banner even when this version was
  // already announced on the device. Release pushes never carry it: a newer version shows, the same one never nags.
  const isTest = (process.env.ZG_PUSH_TEST || '').trim() === '1';
  const mode = (process.env.ZG_PUSH_MODE || '').trim();
  const data = { zg_open: 'update', code: String(code), name: String(name) };
  if (isTest) data.test = '1';
  const message = {
    message: {
      topic: TOPIC,
      data,
      android: { priority: 'high' }
    }
  };
  if (mode !== 'data') {   // shipping shape: Android draws the tray notification itself; 'data' is the old data-only shape
    // System-rendered test: Android draws this from the notification payload even when our app process never
    // runs, so it answers "did it reach the device" without our own drawing code in the way. Real release
    // pushes stay data-only so the in-app banner and its "already announced" record stay the single path.
    message.message.notification = {
      title: 'فيه نسخة جديدة من ألعاب زمان',
      body: 'النسخة ' + name + ' جاهزة. دوس تحديث.'
    };
    message.message.android.notification = {
      channel_id: 'zg_updates',
      icon: 'ic_launcher_mono',
      color: '#2F81F7',
      default_vibrate_timings: true
    };
  }
  const body = JSON.stringify(message);
  const out = await post('fcm.googleapis.com', '/v1/projects/' + sa.project_id + '/messages:send', body,
    { 'Content-Type': 'application/json', Authorization: 'Bearer ' + tok.access_token, 'Content-Length': Buffer.byteLength(body) });
  console.log('fcm topic push sent:', out.trim(), isTest ? '(test)' : '');
})().catch(e => { console.error('fcm push failed:', e.message); process.exit(1); });
