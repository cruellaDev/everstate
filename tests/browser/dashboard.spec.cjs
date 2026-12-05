const {test,expect}=require('@playwright/test');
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
