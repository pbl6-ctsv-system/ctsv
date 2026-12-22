// UI checks against this mock prototype only. Never connects to CTSV, SQL or CA.
const fs = require('node:fs');
const path = require('node:path');
const {chromium, expect} = require(path.join(__dirname, '../../frontend/e2e/node_modules/@playwright/test'));
const root = 'http://127.0.0.1:' + (process.env.PORT || '5211');
const output = path.join(__dirname, 'screenshots');
fs.mkdirSync(output, {recursive:true});
const results = [], errors = [], external = [];
let browser, page;
async function check(name, action) {
  try { await action(); results.push({name,status:'PASS'}); console.log('PASS ' + name); }
  catch (error) { results.push({name,status:'FAIL',error:error.message}); throw error; }
}
async function shot(name) { await page.screenshot({path:path.join(output,name + '.png'),fullPage:!(await page.locator('dialog[open]').count()),animations:'disabled'}); }
const row = label => page.locator('.schedule-row').filter({has:page.locator('strong', {hasText:label})});
async function edit(label) { await page.getByRole('button', {name:'Sửa ' + label, exact:true}).click(); }
async function fillEntry(label, start, end) {
  await page.getByLabel('Tên công việc').fill(label);
  await page.getByLabel('Bắt đầu', {exact:false}).fill(start);
  await page.getByLabel('Kết thúc', {exact:false}).fill(end);
}
async function closeToast() { const button = page.getByRole('button', {name:'Đóng thông báo'}); if(await button.isVisible()) await button.click(); }
function writeReport() { fs.writeFileSync(path.join(__dirname,'verification.json'),JSON.stringify({checkedAt:new Date().toISOString(),target:root,database:'NONE',backend:'NONE',data:'MOCK',desktopOnly:true,results,consoleErrors:errors,externalRequests:external},null,2)); }
(async () => {
  browser = await chromium.launch({headless:true,executablePath:process.env.PROTOTYPE_CHROMIUM || 'C:/Users/USER/AppData/Local/ms-playwright/chromium_headless_shell-1243/chrome-headless-shell-win64/chrome-headless-shell.exe'});
  const context = await browser.newContext({viewport:{width:1440,height:1080},locale:'vi-VN'});
  page = await context.newPage();
  page.on('pageerror', error => errors.push(error.message));
  page.on('console', message => { if(message.type() === 'error') errors.push(message.text()); });
  context.on('request', request => { if (!request.url().startsWith(root) && !request.url().startsWith('file:') && !request.url().startsWith('data:')) external.push(request.url()); });
  await check('Một lịch chung, luôn có khung Tiếp nhận hồ sơ cố định, không có nút xóa',async()=>{
    await page.goto(root); await expect(page.locator('.schedule-row')).toHaveCount(5); await expect(page.locator('.schedule-row.intake')).toHaveCount(1);
    await expect(page.getByRole('heading',{name:'Lịch của đợt',exact:false})).toHaveCount(1);
    await expect(page.getByRole('button',{name:'Xóa Tiếp nhận hồ sơ',exact:true})).toHaveCount(0);
    await expect(page.getByRole('button',{name:'Sửa thời gian tiếp nhận hồ sơ',exact:true})).toBeVisible();
    await shot('01-lich-chung');
  });
  await check('Thêm khoảng thời gian với tên tùy ý, không đổi lịch nhận hồ sơ',async()=>{
    await page.getByRole('button',{name:'Thêm khung thời gian'}).click();
    await fillEntry('Tiếp sinh viên cần hướng dẫn','2027-02-08T08:30','2027-02-09T16:30'); await shot('02-them-khung');
    await page.getByRole('button',{name:'Thêm vào lịch',exact:true}).click(); await expect(page.locator('.schedule-row')).toHaveCount(6);
    await expect(row('Tiếp sinh viên cần hướng dẫn')).toContainText('08/02/2027'); await expect(row('Tiếp nhận hồ sơ')).toHaveClass(/intake/);
    await closeToast(); await shot('03-da-them');
  });
  await check('Sửa được cả tên và thời gian của một khung',async()=>{
    await edit('Tiếp sinh viên cần hướng dẫn');
    await fillEntry('Giải đáp hồ sơ trực tiếp','2027-02-09T09:00','2027-02-10T16:00'); await shot('04-sua-khung');
    await page.getByRole('button',{name:'Lưu thay đổi',exact:true}).click(); await expect(row('Giải đáp hồ sơ trực tiếp')).toContainText('10/02/2027');
    await expect(row('Tiếp sinh viên cần hướng dẫn')).toHaveCount(0);
  });
  await check('Tên trống được báo rõ, không thêm khung lỗi',async()=>{
    await page.getByRole('button',{name:'Thêm khung thời gian'}).click();
    await page.getByRole('button',{name:'Thêm vào lịch',exact:true}).click();
    await expect(page.locator('#entry-error')).toContainText('Nhập tên công việc'); await expect(page.locator('.schedule-row')).toHaveCount(6);
  });
  await check('Thiếu thời gian được báo rõ',async()=>{
    await page.getByLabel('Tên công việc').fill('Kiểm tra lịch'); await page.getByRole('button',{name:'Thêm vào lịch',exact:true}).click();
    await expect(page.locator('#entry-error')).toContainText('Chọn đầy đủ ngày và giờ');
  });
  await check('Chặn kết thúc trước bắt đầu, giữ nội dung đang nhập',async()=>{
    await fillEntry('Kiểm tra lịch','2027-02-12T17:00','2027-02-11T08:00');
    await page.getByRole('button',{name:'Thêm vào lịch',exact:true}).click();
    await expect(page.locator('#entry-error')).toContainText('Thời gian kết thúc'); await expect(page.getByLabel('Tên công việc')).toHaveValue('Kiểm tra lịch'); await shot('05-loi-thoi-gian');
    await page.getByRole('button',{name:'Hủy',exact:true}).click();
  });
  await check('Thêm một thời điểm, không phải nhập khoảng và không dùng làm lịch nhận',async()=>{
    await page.getByRole('button',{name:'Thêm khung thời gian'}).click();
    await page.getByRole('radio',{name:'Một thời điểm',exact:true}).check(); await expect(page.locator('#end-field')).toBeHidden(); await expect(page.locator('#entry-intake')).toHaveCount(0);
    await page.getByLabel('Tên công việc').fill('Họp thống nhất danh sách'); await page.getByLabel('Thời điểm *',{exact:true}).fill('2027-03-01T14:00'); await shot('06-them-thoi-diem');
    await page.getByRole('button',{name:'Thêm vào lịch',exact:true}).click(); await expect(page.locator('.schedule-row')).toHaveCount(7); await expect(row('Họp thống nhất danh sách')).toContainText('01/03/2027');
  });
  await check('Sửa khung cố định chỉ có thời gian, không cho sửa tên hoặc loại khung',async()=>{
    await page.getByRole('button',{name:'Sửa thời gian tiếp nhận hồ sơ',exact:true}).click();
    await expect(page.getByRole('dialog',{name:'Thời gian tiếp nhận hồ sơ',exact:true})).toBeVisible();
    await expect(page.locator('#entry-label-field')).toBeHidden(); await expect(page.locator('#entry-label')).toBeDisabled(); await expect(page.locator('#entry-type-field')).toBeHidden();
    await expect(page.getByRole('checkbox')).toHaveCount(0);
    await page.getByLabel('Mở nhận từ',{exact:false}).fill('2027-02-02T09:00');
    await page.getByLabel('Hạn nộp hồ sơ',{exact:false}).fill('2027-02-13T16:00'); await shot('07-thoi-gian-tiep-nhan');
    await page.getByRole('button',{name:'Lưu thay đổi',exact:true}).click();
    await expect(page.locator('.schedule-row.intake')).toHaveCount(1); await expect(row('Tiếp nhận hồ sơ')).toContainText('13/02/2027'); await expect(row('Tiếp nhận hồ sơ')).toContainText('09:00');
    await expect(row('Giải đáp hồ sơ trực tiếp')).not.toHaveClass(/intake/);
  });
  await check('Hạn nộp không được trước ngày mở nhận',async()=>{
    await page.getByRole('button',{name:'Sửa thời gian tiếp nhận hồ sơ',exact:true}).click();
    await page.getByLabel('Hạn nộp hồ sơ',{exact:false}).fill('2027-02-01T16:00'); await page.getByRole('button',{name:'Lưu thay đổi',exact:true}).click();
    await expect(page.locator('#entry-error')).toContainText('Thời gian kết thúc'); await page.getByRole('button',{name:'Hủy',exact:true}).click();
    await expect(row('Tiếp nhận hồ sơ')).toContainText('13/02/2027');
  });
  await check('Thêm hoặc sửa khung thường không có checkbox nhận hồ sơ',async()=>{
    await edit('Giải đáp hồ sơ trực tiếp'); await expect(page.locator('#entry-label')).toBeEditable(); await expect(page.locator('#entry-type-field')).toBeVisible(); await expect(page.getByRole('checkbox')).toHaveCount(0);
    await page.getByRole('button',{name:'Hủy',exact:true}).click();
  });
  await check('Hủy xóa giữ nguyên dữ liệu',async()=>{
    await page.getByRole('button',{name:'Xóa Giải đáp hồ sơ trực tiếp',exact:true}).click(); await expect(page.locator('#confirmation-message')).toContainText('Giải đáp hồ sơ trực tiếp');
    await shot('08-xac-nhan-xoa'); await page.getByRole('button',{name:'Giữ lại',exact:true}).click(); await expect(page.locator('.schedule-row')).toHaveCount(7);
  });
  await check('Xóa khung thường không tác động lịch nhận hồ sơ cố định',async()=>{
    await page.getByRole('button',{name:'Xóa Giải đáp hồ sơ trực tiếp',exact:true}).click(); await page.getByRole('button',{name:'Xóa khung',exact:true}).click();
    await expect(page.locator('.schedule-row.intake')).toHaveCount(1); await expect(row('Tiếp nhận hồ sơ')).toContainText('13/02/2027'); await shot('09-da-xoa-khung-thuong');
  });
  await check('Hoàn tác xóa khôi phục đúng tên, giờ; khung tiếp nhận giữ nguyên',async()=>{
    await page.getByRole('button',{name:'Hoàn tác',exact:true}).click(); await expect(page.locator('.schedule-row')).toHaveCount(7); await expect(row('Tiếp nhận hồ sơ')).toHaveClass(/intake/); await expect(row('Giải đáp hồ sơ trực tiếp')).toContainText('10/02/2027');
  });
  await check('Khung thường xóa được, không ảnh hưởng khung nhận',async()=>{
    await page.getByRole('button',{name:'Xóa Họp thống nhất danh sách',exact:true}).click(); await page.getByRole('button',{name:'Xóa khung',exact:true}).click(); await expect(page.locator('.schedule-row')).toHaveCount(6); await expect(page.locator('.schedule-row.intake')).toHaveCount(1);
  });
  await check('Xếp lịch theo thời gian, giữ các giá trị',async()=>{
    await page.getByRole('button',{name:'Xếp theo thời gian',exact:false}).click();
    await expect(page.locator('.schedule-row').nth(1)).toContainText('Giải đáp hồ sơ trực tiếp'); await expect(page.locator('.schedule-row')).toHaveCount(6);
  });
  await check('Xem trước đúng lịch và đúng thời gian nhận, quay lại sửa được',async()=>{
    await page.getByRole('link',{name:'Xem trước',exact:true}).first().click(); await expect(page.getByRole('heading',{name:'Xem trước lịch của đợt'})).toBeVisible(); await expect(page.locator('.timeline-item')).toHaveCount(6);
    await expect(page.locator('.definition')).toContainText('13/02/2027'); await expect(page.locator('.definition')).toContainText('Mở nhận từ'); await closeToast(); await shot('10-xem-truoc');
    await page.getByRole('link',{name:'Tiếp tục chỉnh sửa',exact:false}).click(); await expect(page.locator('.schedule-row')).toHaveCount(6);
  });
  await check('Refresh giữ bản đang soạn trong storage riêng của prototype',async()=>{
    await page.reload(); await expect(page.locator('.schedule-row')).toHaveCount(6); await expect(row('Tiếp nhận hồ sơ')).toHaveClass(/intake/); await expect(row('Tiếp nhận hồ sơ')).toContainText('13/02/2027');
  });
  await check('Lưu nháp, xem danh sách và mở lại lịch đã chỉnh',async()=>{
    await page.getByRole('button',{name:'Lưu nháp',exact:true}).first().click(); await expect(page.getByRole('heading',{name:'Đợt xét MGHP',exact:true})).toBeVisible(); await expect(page.locator('.round-card')).toContainText('6 khung thời gian'); await closeToast(); await shot('11-da-luu-nhap');
    await page.reload(); await expect(page.locator('.round-card')).toContainText('6 khung thời gian'); await page.getByRole('link',{name:'Chỉnh sửa',exact:true}).click(); await expect(page.locator('.schedule-row')).toHaveCount(6);
  });
  await check('Xóa hết khung tùy ý vẫn còn Tiếp nhận hồ sơ; thêm công việc tiếp được',async()=>{
    for (const label of ['Giải đáp hồ sơ trực tiếp','Nhận giấy tờ bổ sung','Đối chiếu bản cứng','Họp Hội đồng','Thông báo kết quả']) {
      await page.getByRole('button',{name:'Xóa ' + label,exact:true}).click(); await page.getByRole('button',{name:'Xóa khung',exact:true}).click();
    }
    await expect(page.locator('.schedule-row')).toHaveCount(1); await expect(page.locator('.schedule-row.intake')).toHaveCount(1); await expect(page.getByRole('heading',{name:'Chưa có lịch công việc khác',exact:true})).toBeVisible(); await closeToast(); await shot('12-chi-con-lich-tiep-nhan');
    await page.getByRole('button',{name:'Thêm khung thời gian',exact:false}).click(); await expect(page.getByRole('dialog',{name:'Thêm khung thời gian'})).toBeVisible(); await page.getByRole('button',{name:'Hủy',exact:true}).click();
  });
  await check('Khôi phục ví dụ chỉ tác động dữ liệu mock, đúng 5 khung',async()=>{
    await page.getByRole('button',{name:'Khôi phục ví dụ ban đầu',exact:true}).click(); await expect(page.locator('.schedule-row')).toHaveCount(5); await expect(page.locator('.schedule-row.intake')).toHaveCount(1);
  });
  await check('Desktop 1280: không tràn ngang, các nút sửa/xóa hiện đủ',async()=>{
    await page.setViewportSize({width:1280,height:900});
    expect(await page.evaluate(()=>document.documentElement.scrollWidth <= innerWidth)).toBe(true);
    await expect(page.getByRole('button',{name:'Sửa thời gian tiếp nhận hồ sơ',exact:true})).toBeInViewport(); await expect(page.getByRole('button',{name:'Xóa Nhận giấy tờ bổ sung',exact:true})).toBeInViewport();
    await page.getByRole('button',{name:'Sửa thời gian tiếp nhận hồ sơ',exact:true}).click(); await expect(page.locator('#entry-submit')).toBeInViewport(); await page.getByRole('button',{name:'Hủy',exact:true}).click();
    await page.setViewportSize({width:1440,height:1080}); await closeToast();
  });
  await check('Mở trực tiếp file HTML vẫn thêm và sửa lịch được',async()=>{
    const direct = await context.newPage(); await direct.goto('file:///' + path.join(__dirname,'index.html').replaceAll('\\','/'));
    await expect(direct.locator('.schedule-row')).toHaveCount(5); await direct.getByRole('button',{name:'Thêm khung thời gian'}).click();
    await direct.getByLabel('Tên công việc').fill('Lịch tự đặt trên file HTML'); await direct.getByLabel('Bắt đầu',{exact:false}).fill('2027-02-03T08:00'); await direct.getByLabel('Kết thúc',{exact:false}).fill('2027-02-03T17:00');
    await direct.getByRole('button',{name:'Thêm vào lịch',exact:true}).click(); await expect(direct.locator('.schedule-row')).toHaveCount(6); await direct.close();
  });
  await check('Không có lỗi JavaScript, không gọi API hoặc dịch vụ bên ngoài',async()=>{
    expect(errors).toEqual([]); expect(external).toEqual([]);
  });
  writeReport(); console.log(JSON.stringify({pass:results.length,fail:0,url:root,db:'NONE',data:'MOCK'})); await browser.close();
})().catch(async error => {
  console.error(error.stack); writeReport();
  if(page) await page.screenshot({path:path.join(output,'failure.png'),fullPage:true}).catch(()=>{});
  console.error('Browser kept open for investigation; end with Ctrl+C after inspection.');
  process.exitCode = 1;
});
