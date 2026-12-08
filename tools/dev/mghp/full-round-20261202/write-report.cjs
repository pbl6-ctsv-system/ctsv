const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const out=path.resolve(__dirname,'../../../../docs/mghp/full-round-20261202'),read=f=>JSON.parse(fs.readFileSync(path.join(out,f),'utf8').replace(/^\uFEFF/,''));
const r=read('browser-evidence.json'),sql=read('sql-final.json'),students=read('students.json'),backup=read('backup.json');
assert(r.completed&&r.failures.every(f=>f.resolved)&&r.pageErrors.length===0);assert.equal(sql.resultCount,9);
const final=n=>n===11?'Chờ xét đợt sau':n===2||n===12?'Từ chối bản cứng':n===13||n===14?'Từ chối online':n===15?'Đã rút':'Đã công bố hưởng';
const table=students.students.map(s=>`|${s.n}|${s.username}|${s.studentCode}|${s.name}|M${s.m}|${final(s.n)}|`).join('\n');
const checks=r.cases.map(c=>`|${c.id}|PASS|`).join('\n');
const errors=r.failures.map(f=>`|${f.action}|${f.classification}|${f.resolution}|${f.proof}|`).join('\n');
const md=`# Kết quả kiểm thử một đợt MGHP từ tạo đến Hoàn tất

Ngày 02/12/2026. **PASS hành trình chính đã yêu cầu**, với phạm vi và giới hạn bên dưới. Đây là kiểm thử trên dữ liệu mẫu, không phải nghiệm thu tính pháp lý giấy tờ hoặc chứng nhận sẵn sàng production toàn hệ thống.

## Kết quả thực tế

- Một đợt **Miễn giảm học phí học kỳ I · Đợt 1**, mã **MGHP-HK1-2026-01**, ID50057, năm2026–2027/Học kỳ I. Trạng thái cuối **completed**.
- 15 tài khoản riêng,15 hồ sơ riêng, đủM1–M9; nộp qua form/upload thật. 18 bản nộp gồm15 lần đầu và3 lần bổ sung.
- Online:12 đạtV1,2 từ chối có lý do,1 rút. Hồ Thanh Thảo có2 yêu cầu/2 phản hồi/3 bản nộp; Ngô Quang Minh có1 yêu cầu/2 bản nộp.
- Bản cứng:10 đạtV2,2 từ chối có lý do. Chốt nguồn thật quaUI.
- Hội đồng:9 được chọn,1 chờ xét đợt sau có lý do, giữ bản trước/sau họp và hash nguồn.
- Ký thật CA DUT: **4/4 bước completed**, BB CV→PHT; QĐ PP→PHT. QĐ chỉ chuẩn bị lượt ký sau khi BB hoàn tất. PP xác nhận đã xem trong dialog ký.
- Bốn output riêng tại CTSV: BB30090/30091, QĐ30092/30093. Đã xem trang2, tải bằng nút trênUI và so SHA-256 đủ4 file; từng bước có \`cryptographic_verified\`. CA dùng **mode TEST, danh tínhE/C đã cấu hình**, không phải stub; không dùng làm bằng chứng chức danh pháp lý.
- Công bố quaUI tạo1 công bố/9 kết quả. Portal **ready**, đợt **completed**. Kiểm đủ15 tài khoản:9 có đúng1 kết quả khớp từng người/quá trình học/chính sách/mức/khoảng nguồn chốt,6 không có grant. Sinh viên dời xét thấy lý do; sinh viên từ chối thấy lý do đúng giai đoạn.
- **${r.cases.length} nhóm assertion/checkpoint đạt**,0 lỗi JavaScript,0 lỗi thực thi còn mở. Đây là harness Playwright tương tác, không phải số test độc lập của Playwright Test runner. Có${r.failures.length} lần lỗi ban đầu đã giữ nguyên dấu vết và đối chiếu lại, chi tiết ở dưới.

## Môi trường và cách kiểm

|Thành phần|Thực tế|
|---|---|
|Frontend|https://127.0.0.1:5173 — React thật qua launcher DEV|
|Backend|https://127.0.0.1:8443 — Spring Boot thật|
|Database|localhost\\DEV2022 / ctsv_dev, FlywayV55; không nâng migration|
|Storage|Cloudinary thật;101 metadata tệp sau lượt, gồm75 tệp giữ lại và26 tệp mới|
|CA|CA DUT thật, TEST identitiesE/C, đúng4 lệnh ký chủ động|
|Mock/stub|Không intercept/mock API nghiệp vụ. PDF sinh viên từ kho mẫu; kiểm bản cứng là thao tác mô phỏng trên giấy mẫu|
|G8|**WAIVED BY OWNER**, không ghi PASS|

Lệnh tại \`D:\\7rd_semester\\pbl6_src\\ctsv\`:

- \`node frontend/e2e/full-round-dev.cjs\`: driver giữ browser context, đăng nhập1 lần/tài khoản, thao tác từng action và giữ context khi lỗi. Mật khẩu/JWT chỉ trongRAM, không lưu storageState.
- \`node --check frontend/e2e/full-round-dev.cjs\` và \`node --check frontend/e2e/full-round-dev-actions.cjs\`: exit0.
- Đọc \`tools/dev/mghp/full-round-20261202/verify-final.sql\` bằng SqlClient: SELECT thật, assertions postflight đạt; xem sql-final.json.
- \`.\\dev.ps1 status\`: Backend PID12352 vàFrontend PID8444 đangRUNNING, đúngctsv_dev.
- \`pdfinfo\` và \`pdftoppm\`: mỗi văn bản2 trangA4, không khóa; đã xem ảnh render PDF gốc và PDF đủ2 chữ ký. Poppler cảnh báo thiếu display font Symbol/ArialUnicode khi render trang có chữ ký; ảnh thực tế vẫn hiển thị nội dung và chữ ký, không dùng cảnh báo này thành lỗi nghiệp vụ.

**Không chạy lại driver/seed/cleanup của lượt này.** Các helper một lần đã chặn ghi đè evidence và từ chối purge trước khi kết nốiSQL nếu có hậu kiểm. Dữ liệu đang giữ để owner xem.

## Tài khoản và cách owner xem

Mật khẩu15 tài khoản thử dùng cùng mật khẩu hiện có của tài khoản sinh viênDEV; không ghi mật khẩu trong báo cáo. CV/PP/PHT dùng tài khoản DEV đã cấu hình, không cấp thêm quyền nghiệp vụ cho Admin.

1. CV vào Đợt xét MGHP, chọn đợt trên; xem4 mục Tổng quan / Hồ sơ của đợt / Lịch sử đợt / Văn bản & kết quả.
2. CV vào Tài liệu ký số, mở hai văn bản của đợt; lịch sử giữ PDF gốc, sau người thứ nhất và sau người thứ hai.
3. SV01/10 xem kết quả được hưởng; SV02/12 xem từ chối bản cứng; SV13/14 xem từ chối online; SV11 xem chờ xét đợt sau và lý do; SV15 xem đã rút.
4. Mở **index.html** trong thư mục báo cáo để xem ảnh theo thứ tự với nút Trước/Sau. PDF đủ ký: **signed-BB-2.pdf**, **signed-QD-2.pdf**.

|STT|Tài khoản|MSSV|Họ tên|Diện|Kết quả cuối|
|---|---|---|---|---|---|
${table}

## Các nhánh đã kiểm thêm

- Không đủPDF/checklist thì nút duyệtV1 bị khóa; chuyển qua lại3 PDF khác nhau có nội dung canvas.
- Từ chối online/bản cứng phải có lý do; duyệt không bắt nhập lý do.
- Chốt online bị khóa khi còn hồ sơ chờ; chốt tự đóng nhận và chỉ chuyển12 V1 sang bản cứng. Chốt bản cứng bị khóa khi còn việc.
- Không lặp tiêu chíV1 ở bản cứng; kiểm giấy và khoảng hưởng từng người.
- SV01 đọc hồ sơSV02 và chiều ngược lại nhận404; SV đọc ngữ cảnh đánh giá403; Auth Admin bị chặn directURL xét hồ sơ.
- Trước công bố: Portal SV rỗng và không thấy kết quả Hội đồng nội bộ. Chưa ký đủ thì công bố bị khóa.
- PHT chưa đến lượt không có nút ký; PP xem được biên bản liên quan. PP/PHT rời tài liệu ngay sau202 khiqueued, worker vẫn hoàn tất. Không gửi lại lệnh ký.
- Sau công bố: chính sách/mức/khoảng Portal khớp danh sách khóa theo từng người, refresh giữ kết quả; chi tiết/lịch sử, mobile390px không tràn, thông báo dẫn đúng màn kết quả;4 mục lưu trữ hoạt động.

## Những gì chưa được chứng minh trong lượt này

${r.notVerified.map(s=>'- '+s).join('\n')}

Không chạy lại toàn bộ unit/integration/regression suite vì không sửa code Java/React nghiệp vụ. Không kiểm E2E riêng các moduleSHCN/Học bổng/DRL; chúng nằm ngoài task. Không kiểm luồng nhận hồ sơ dời sang đợt thứ2 vì task này kết thúc ở công bố đợt1; bản dời xét được giữ đúng để xử lý sau.

## Dọn dữ liệu và điều chỉnh fixture

- Owner cho xóa dữ liệu MGHP trongDB, giữ PDFcloud. BackupCOPY_ONLY/CHECKSUM và RESTOREVERIFYONLY đạt: \`${backup.backup}\`.
- Dọn61 bảng/vùng được whitelist; khôi phục ràng buộc/trigger trong transaction và đối chiếu108 vùng dữ liệu giữ lại trướccommit. Hậu kiểm0 đợt/0 hồ sơ/0 công bố/0 văn bảnMGHP;75 metadata cloud giữ nguyên. KhôngDROP/RESET/TRUNCATE/repair hoặc sửa Flywayhistory.
- Wrapper đọc resultset lỗi sau khi SQLcleanup đãcommit; đọc postflight riêng để xác nhận, **không chạy lại delete**.
- Tạo15 account/identity/student/process và dữ liệu nền tên dễ đọc. Lần tạo đầu rollback do số thứ tự học kỳ trùng; lần sau dùng số thứ tự kế tiếp. BindingUUID được chuẩn hóa chữ thường đúng hợp đồng Foundation, không nới quyền.
- Phát hiện fixtureEL cũ M2 physical10025 chiếm số5 nhưng bộ đếmphysical vẫn5. Đã SELECT/log chứng minh và chỉnh **đúng một bộ đếm5→6**, cóguard/audit, không thay nội dung/lịch sử policy. Các policy mới sao chép nguyên quy tắc từ bộM1–M9 rồi đổi tên dễ đọc quaUI.
- Không sửa Java,React production, migration hoặc APIcontract; không commit/push/merge. Chỉ thêm driver/helpers/evidence; các thư mục prototype và tài liệuAuth/RBAC từ công việc khác giữ nguyên.

## Lỗi ban đầu và cách xác minh lại

|Action|Phân loại|Xử lý thực tế|Bằng chứng đạt sau đó|
|---|---|---|---|
${errors}

Các dòng trên là lỗi đã gặp thật, không xóa để làm báo cáo xanh. Hai lầnHTTP409 M2 nằm trong phần chuẩn bị fixture; các lỗilocator/đọcbody được phân biệt với lỗi ứng dụng. Snapshot lần đầu trong bộ ảnh08 của Thảo bị tênfile trùng khi driver chưa cập nhậtID request mới; bằng chứng cả2 vòng là v1-snapshot.json và ảnh32/33, không dựng lại ảnh quá khứ.

## Review và dữ liệu hậu kiểm

Reviewer độc lập chỉ đọc source/evidence/hash, không vận hànhDB/browser. Đã bổ sung guard chống purge/replay, kiểm badge và lý do SV theo đúng source, đối chiếu Portal với từng dòng chốt; các negativecase chưa chạy ghi rõ phía trên. Đây không thay thếG8 miễn bởiowner.

\`\`\`json
${JSON.stringify(sql,null,2)}
\`\`\`

## Danh sách checkpoint đã chạy

|ID|Kết quả|
|---|---|
${checks}
`;
fs.writeFileSync(path.join(out,'report.md'),md);
const images=fs.readdirSync(out).filter(f=>/^\d\d-.*\.png$/.test(f)).sort((a,b)=>a.localeCompare(b,'vi',{numeric:true}));
const html=`<!doctype html><html lang="vi"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Ảnh hành trình MGHP</title><style>body{font:16px Arial;margin:0;background:#eef4f3;color:#153a3c}header{padding:18px 24px;background:white;border-bottom:1px solid #ccd}nav{position:sticky;top:0;display:flex;gap:10px;align-items:center;background:white;padding:12px;flex-wrap:wrap;border-bottom:1px solid #ccd}button,select,a{font:inherit;padding:10px;border:1px solid #abc;border-radius:6px;color:inherit;background:white}select{flex:1;min-width:220px}main{max-width:1440px;margin:20px auto}img{display:block;width:100%;height:auto;background:white}p{margin:12px 24px}a{display:inline-block;text-decoration:none}</style><header><strong>Hành trình thực tế MGHP · 15 sinh viên · 02/12/2026</strong><p>${r.cases.length} checkpoint · CA DUT thật ở chế độTEST · DBctsv_dev</p><a href="report.md">Báo cáo</a> <a href="signed-BB-2.pdf">Biên bản đủ ký</a> <a href="signed-QD-2.pdf">Quyết định đủ ký</a></header><nav><button id="prev">← Trước</button><select id="pick" aria-label="Chọn ảnh kiểm thử"></select><button id="next">Sau →</button><span id="count"></span></nav><p id="caption"></p><main><img id="view" alt="Ảnh giao diện CTSV đã kiểm thử"></main><script>const files=${JSON.stringify(images)};let current=0;const pick=document.querySelector('#pick');files.forEach((f,i)=>pick.add(new Option(f,i)));function show(i){current=Math.max(0,Math.min(files.length-1,i));pick.value=current;document.querySelector('#view').src=files[current];document.querySelector('#caption').textContent=files[current];document.querySelector('#count').textContent=(current+1)+' / '+files.length;document.querySelector('#prev').disabled=current===0;document.querySelector('#next').disabled=current===files.length-1;}pick.onchange=()=>show(+pick.value);document.querySelector('#prev').onclick=()=>show(current-1);document.querySelector('#next').onclick=()=>show(current+1);show(0);</script></html>`;
fs.writeFileSync(path.join(out,'index.html'),html);console.log(JSON.stringify({report:'report.md',gallery:'index.html',images:images.length,checkpoints:r.cases.length}));
