const {test,expect}=require('@playwright/test');
const {randomUUID}=require('node:crypto');
test('authentication problem keeps report download disabled',async({page})=>{
  await page.goto('http://127.0.0.1:8080');
  await page.locator('#token').fill('0'.repeat(64));
  await page.getByRole('button',{name:'Compare state'}).click();
  await expect(page.locator('#status')).toContainText('HTTP 401 · UNAUTHORIZED');
  await expect(page.getByRole('button',{name:'Download report'})).toBeDisabled();
  await expect(page.locator('#result')).toBeHidden();
});
test('preview and download actual recovery report',async({page})=>{
  await page.goto('http://127.0.0.1:8080');
  await page.locator('#token').fill(process.env.TOKEN);
  await page.getByRole('button',{name:'Compare state'}).click();
  await expect(page.locator('#summary')).toHaveText('2 compared · 2 differences');
  await expect(page.locator('#rows')).toContainText('SNAPSHOT_ABSENCE_UNCONFIRMED');
  await expect(page.locator('#status')).toContainText('not server-verified');
  await expect(page.locator('#rows')).toContainText('REVOKED_OR_DELETED_PRESENT');
  const downloadPromise=page.waitForEvent('download');
  await page.getByRole('button',{name:'Download report'}).click();
  const download=await downloadPromise;
  expect(download.suggestedFilename()).toBe('everstate-recovery-report.json');
  const fs=require('node:fs/promises');
  const report=JSON.parse(await fs.readFile(await download.path(),'utf8'));
  expect(report.items).toHaveLength(2);
  expect(report.schemaVersion).toBe(2);
  expect(report.snapshotAssessment).toBe('INCONCLUSIVE');
  expect(report.items.every(i=>i.difference.action==='REVIEW')).toBe(true);
});
test('snapshot comparison preserves precise JSON numbers',async({page,request})=>{
  const resourceType='browser-precision-'+randomUUID();
  const payload='{"decimal":0.12345678901234567890123456789,"integer":9007199254740993,"scientific":1.234567890123456789e+30}';
  const appended=await request.post('http://127.0.0.1:8080/v1/journal',{
    headers:{Authorization:'Bearer '+process.env.TOKEN,'Content-Type':'application/json'},
    data:'{"resourceType":'+JSON.stringify(resourceType)+',"resourceId":"precise","expectedVersion":0,"idempotencyKey":'+JSON.stringify(randomUUID())+',"operation":"REGISTER","payload":'+payload+'}'
  });
  expect(appended.ok()).toBe(true);
  await page.goto('http://127.0.0.1:8080');
  await page.locator('#token').fill(process.env.TOKEN);
  await page.locator('#type').fill(resourceType);
  await page.locator('#snapshot').fill('[{"resourceId":"precise","version":1,"payload":'+payload+'}]');
  await page.getByRole('button',{name:'Compare state'}).click();
  await expect(page.locator('#summary')).toHaveText('1 compared · 0 differences');
});
test('snapshot comparison does not hide a rounded integer difference',async({page,request})=>{
  const resourceType='browser-integer-'+randomUUID();
  const appended=await request.post('http://127.0.0.1:8080/v1/journal',{
    headers:{Authorization:'Bearer '+process.env.TOKEN,'Content-Type':'application/json'},
    data:'{"resourceType":'+JSON.stringify(resourceType)+',"resourceId":"integer","expectedVersion":0,"idempotencyKey":'+JSON.stringify(randomUUID())+',"operation":"REGISTER","payload":{"integer":9007199254740992}}'
  });
  expect(appended.ok()).toBe(true);
  await page.goto('http://127.0.0.1:8080');
  await page.locator('#token').fill(process.env.TOKEN);
  await page.locator('#type').fill(resourceType);
  await page.locator('#snapshot').fill('[{"resourceId":"integer","version":1,"payload":{"integer":9007199254740993}}]');
  await page.getByRole('button',{name:'Compare state'}).click();
  await expect(page.locator('#summary')).toHaveText('1 compared · 1 differences');
  await expect(page.locator('#rows')).toContainText('PAYLOAD_MISMATCH');
});
test('report download preserves exact numbers and unsafe versions are not displayed rounded',async({page})=>{
  const rawReport='{"compared":1,"items":[{"difference":{"resourceId":"large-version","kind":"STALE","observedVersion":9007199254740993,"journalVersion":9223372036854775807},"guidance":"Review evidence."}],"warning":"Review only.","snapshotWarning":"Snapshot is not server-verified."}';
  await page.route('**/v1/journal/reconcile/report',route=>route.fulfill({status:200,contentType:'application/json',body:rawReport}));
  await page.goto('http://127.0.0.1:8080');
  await page.locator('#token').fill(process.env.TOKEN);
  await page.getByRole('button',{name:'Compare state'}).click();
  await expect(page.locator('#summary')).toHaveText('1 compared · 1 differences');
  await expect(page.locator('#rows tr td').nth(2)).toHaveText('See exact downloaded report');
  await expect(page.locator('#rows tr td').nth(3)).toHaveText('See exact downloaded report');
  const downloadPromise=page.waitForEvent('download');
  await page.getByRole('button',{name:'Download report'}).click();
  const downloaded=await downloadPromise;
  const fs=require('node:fs/promises');
  expect(await fs.readFile(await downloaded.path(),'utf8')).toBe(rawReport);
});
