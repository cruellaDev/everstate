const {test,expect}=require('@playwright/test');
test('preview and download actual recovery report',async({page})=>{
  await page.goto('http://127.0.0.1:8080');
  await page.locator('#token').fill(process.env.TOKEN);
  await page.getByRole('button',{name:'Compare state'}).click();
  await expect(page.locator('#summary')).toHaveText('2 compared · 2 differences');
  await expect(page.locator('#rows')).toContainText('MISSING_FROM_SNAPSHOT');
  await expect(page.locator('#rows')).toContainText('REVOKED_OR_DELETED_PRESENT');
  const downloadPromise=page.waitForEvent('download');
  await page.getByRole('button',{name:'Download report'}).click();
  const download=await downloadPromise;
  expect(download.suggestedFilename()).toBe('everstate-recovery-report.json');
  const fs=require('node:fs/promises');
  const report=JSON.parse(await fs.readFile(await download.path(),'utf8'));
  expect(report.items).toHaveLength(2);
  expect(report.items.every(i=>i.difference.action==='REVIEW')).toBe(true);
});
