# Nguồn triển khai UI · DRL-108 và DRL-109

**Phiên bản 1.0-ui · Khung UI được người dùng chốt.** Bản này hợp nhất demo đã duyệt và các quyết định bổ sung: hai cột tổng điểm, thứ tự cột phía LT, không hiển thị xếp loại, giữ phần chưa lưu khi hết hạn. Các chi tiết tích hợp được đánh dấu **Chờ contract** bên dưới; không coi chúng là endpoint đã phát hành hoặc quyết định nghiệp vụ mới.

## 1. Cách dùng bản nguồn

| Cần đối chiếu | Nguồn |
|---|---|
| Màn hình, bố cục, câu chữ, tương tác và responsive của hai task | **UI-BRIEF.md này**; [demo tương tác](http://127.0.0.1:5193/) minh họa cùng phiên bản. |
| Danh mục quyết định và trạng thái phê duyệt | [reference.json](reference.json), được hiển thị trong màn hình **Đối chiếu** của demo. |
| Chủ thể, thời hạn, nguồn điểm, điều kiện chốt | [Business §7–9](../../../../docs/business.md#7-giai-đoạn-2--sv-tự-đánh-giá). |
| Quyền, DTO, endpoint, lỗi và header | [API](../../../../docs/api.md), [hợp đồng cá nhân](../../../../docs/api/personal.md); bổ sung contract DRL-109 trước code phụ thuộc. |
| Ranh giới FE, giữ input và phục hồi | [Architecture §5](../../../../docs/architecture.md#chuan-ui-viewport). |
| Phạm vi, thứ tự thực hiện và tiêu chí task | [Plan DRL-108](../../../../docs/plan.md#drl-108), [DRL-109](../../../../docs/plan.md#drl-109). |

Demo là **nguồn hình thức và hành vi UI**, không là mã nghiệp vụ để sao chép nguyên trạng. Dữ liệu SV, quyền và ghi điểm trong demo đều **SIMULATED**, không kết nối Auth/HTTP nghiệp vụ/SQL/SYNC/DEV. Mọi giá trị mã hóa cứng, thanh chọn tình huống, thay vai trò và nút mô phỏng sự kiện chỉ phục vụ xem mẫu.

Khi triển khai, giữ năm tài liệu chuẩn; dẫn tới bản nguồn này thay vì tạo thêm brief song song. Bất đồng về luật/quyền/contract phải giải quyết ở nguồn chuẩn trước code phụ thuộc. Không cập nhật tiến độ hay kết luận task hoàn thành chỉ vì UI khớp demo.

## 2. Người dùng, tác vụ và phạm vi

| Người thao tác | Tác vụ | Quyền và giới hạn |
|---|---|---|
| SV | Mở phiếu của mình, tự chấm, lưu nháp, xác nhận, theo dõi hai tổng ở danh sách. | Đọc và ghi được kiểm độc lập; nháp chỉ chủ phiếu được xem. |
| LT | Theo dõi lớp–đợt được giao, chấm từng phiếu đã được SV xác nhận, lưu điểm lớp, chốt toàn lớp. | Phân công hiện hành; chỉ ghi trong khung lớp, trước chốt. LT được chấm cả phiếu của mình nhưng không được đọc nháp của mình trong vùng Lớp. |
| GVCN | Xem danh sách, tiến độ, phiếu theo mốc của lớp được giao. | Dùng cùng vùng Lớp ở chế độ đọc; không sửa điểm hoặc chốt lớp. |

**Ngoài phạm vi:** thông tin họp/điểm danh, lập PDF, ký số, bàn giao, cấp hạn cho SV, đổi phân công, điều chỉnh CTSV, tờ trình, biểu đồ xếp loại và tra cứu điểm cuối học kỳ. Các phần này vẫn theo task/contract tương ứng. Không thêm tự lưu, lưu hàng loạt, chấm thay SV chưa xác nhận, mở lại xác nhận, hoàn tác chốt, role-switcher production hoặc cache nháp trong trình duyệt.

## 3. Năm màn hình và điều hướng

```text
AppShell M1
├─ Cá nhân → Điểm rèn luyện
│  └─ Danh sách phiếu cá nhân [Hiện hành | Lịch sử]
│     └─ Phiếu tự đánh giá
└─ Lớp → Điểm rèn luyện
   └─ Danh sách lớp được giao [Hiện hành | Lịch sử]
      └─ Tổng quan lớp–đợt
         └─ Phiếu chấm điểm lớp
```

- **Hiện hành** gồm các đợt `OPEN` trong phạm vi: chưa đến khung, đang chấm, hết hạn hoặc đã chốt lớp nhưng chưa công bố. **Lịch sử** là `PUBLISHED`, chỉ đọc. Đợt `DRAFT` không xuất hiện; direct URL không được tiết lộ đối tượng.
- Cá nhân và Lớp là hai vùng tác vụ riêng, không chuyển quyền theo việc chọn giao diện. Cùng một người có thể vào cả hai nếu đủ quyền; GVCN không vì dùng chung component mà có quyền LT.
- Chỉ tải chi tiết khi mở một phiếu. Không mở hàng loạt phiếu để dựng danh sách hay bộ đếm.
- Lưu thành công ở lại phiếu; xác nhận thành công ở lại phiếu đã khóa. Chốt thành công đóng dialog, ở lại Tổng quan lớp. Không tự chuyển sang SV tiếp theo.
- Quay lại đúng danh sách, giữ tab, từ khóa, bộ lọc, trang và vị trí cuộn trong phiên phù hợp. Đổi tài khoản/quyền làm mất phạm vi thì dọn ngữ cảnh cũ.
- Cá nhân theo `/ca-nhan/drl?roundLifecycle=ACTIVE|HISTORY`; vùng Lớp bám `/lop/drl` của registry M1. Cú pháp route chi tiết cần chốt cùng contract; query `screen/scenario/actor` của demo không phải route production.

## 4. Phác bố cục năm màn hình

### 4.1 Danh sách phiếu cá nhân · DRL-108, bổ sung điểm lớp ở DRL-109

**Bổ sung theo yêu cầu owner khi chuẩn bị commit DRL-107–109 ngày 21/12/2026:** Hiện hành/Lịch sử dùng `EditorialTabs` của M1, gồm điều hướng bàn phím và vùng nội dung liên kết đúng tab. Khi API trả đúng một phiếu hiện hành trên toàn bộ tập kết quả, hiện tên đợt/học kỳ, trạng thái, hạn hiệu lực, hai tổng **Điểm cá nhân → Điểm lớp** và một lối **Mở phiếu** trong khối thông tin phẳng theo M1. Không dựng bảng một dòng hoặc điều khiển phân trang. Giữ `—`, `0,0`, nguồn điểm và nhãn Chưa chính thức như bảng. Chỉ mở chi tiết khi người dùng chọn Mở phiếu.

Bảng dưới dùng cho lịch sử hoặc khi có nhiều phiếu hiện hành. Không mã hóa cứng hệ thống luôn có một phiếu: giới hạn nghiệp vụ là một đợt chưa công bố **trong từng học kỳ**.

```text
Cá nhân / Điểm rèn luyện
Danh sách phiếu cá nhân
[Hiện hành] [Lịch sử]
┌──────────────────┬───────────┬─────────────┬──────────────┬──────────┬──────────┐
│ Đợt / Học kỳ     │ Trạng thái│ Hạn xác nhận│ Điểm cá nhân │ Điểm lớp │ Thao tác │
├──────────────────┼───────────┼─────────────┼──────────────┼──────────┼──────────┤
│ Đợt HK I…        │Đã xác nhận│ ngày, giờ VN│     76,0     │  71,0    │ Mở phiếu │
│ Năm học…         │           │             │              │Chưa chính thức     │
└──────────────────┴───────────┴─────────────┴──────────────┴──────────┴──────────┘
[Phân trang theo dữ liệu API khi cần]
```

- Hai tổng **Điểm cá nhân → Điểm lớp** ở ngay danh sách hoặc khối một đợt hiện hành, không thêm khối kết quả lặp dưới phiếu chi tiết.
- Không hiển thị xếp loại: không cột riêng, không dòng phụ, không tooltip thay thế.
- Hạn là hạn hiệu lực của chính phiếu, hiển thị đủ ngày/giờ Việt Nam; hạn bổ sung có chú thích. Không dùng nhầm hạn chung.
- Điểm lấy từ dữ liệu đã được backend cho đọc, không lấy tổng input đang gõ hoặc tổng nháp để lấp danh sách.
- Chưa có dữ liệu điểm hiện `—`; số 0 hợp lệ hiện `0,0`. Quy tắc nguồn ở mục 6.

### 4.2 Phiếu tự đánh giá · DRL-108

```text
Cá nhân / Điểm rèn luyện / Phiếu tự đánh giá            [Về danh sách]
Sinh viên · MSSV | Lớp đánh giá | Bắt đầu | Hạn hiệu lực
Trạng thái phiếu / cảnh báo theo tình huống
Tên biểu mẫu · phiên bản · hướng dẫn chung
┌─────┬─────────────────────────────────┬────────┬──────────┐
│ STT │ Tiêu chí và hướng dẫn           │ Tối đa │ Tự chấm │
├─────┴─────────────────────────────────┼────────┼──────────┤
│ ⌄ I. Ý thức…             5/5 tiêu chí │  20,0  │  13,0   │
├─────┬─────────────────────────────────┼────────┼──────────┤
│ 1.  │ Tiêu chí in đậm                 │   6,0  │ [      ]│
│     │ – Hướng dẫn của tiêu chí        │        │         │
│ …   │ …                               │        │         │
├─────┴─────────────────────────────────┼────────┼──────────┤
│ Tổng điểm tự chấm                     │ 100,0  │  60,0   │
└───────────────────────────────────────┴────────┴──────────┘
Phản hồi ghi / lỗi / thay đổi chưa lưu
                                      [Lưu nháp] [Xác nhận]
```

Một bảng duy nhất chứa toàn bộ nhóm/tiêu chí. Tổng trong bảng là tổng phần cá nhân đang trình bày; khi là nháp phải gắn rõ trạng thái nháp, không coi là tổng đã xác nhận ở danh sách.

### 4.3 Danh sách lớp được giao · DRL-109

```text
Lớp / Điểm rèn luyện
Danh sách lớp được giao
[Hiện hành] [Lịch sử]
Lớp / Đợt / Học kỳ | Trạng thái | Lịch chấm lớp | Tiến độ | Mở lớp
```

Gom thông tin nhận diện trong một ô như M1. Hiện tiến độ SV xác nhận; từ đầu khung lớp mới thêm tiến độ LT. Không có danh sách nháp hoặc dữ liệu ngoài lớp được giao. Sĩ số/bộ đếm là toàn phạm vi lớp–đợt, không tính từ trang hiện tại.

### 4.4 Tổng quan lớp–đợt · DRL-109

```text
Tổng quan lớp–đợt                                      [Về danh sách]
Lớp đánh giá · Đợt · Học kỳ
Sĩ số | SV đã xác nhận | LT thực sự đã chấm | Điều kiện chốt / Hoàn tất sau chốt
[Tìm MSSV hoặc họ tên]
[Tất cả] [Chờ SV xác nhận] [Chờ LT chấm] [LT đã chấm]
MSSV | Họ tên | SV xác nhận | LT chấm | Điểm cá nhân | Điểm lớp | Thao tác
…
[Phân trang khi cần]
Chốt điểm toàn lớp · Không thể hoàn tác                 [Chốt điểm lớp]
```

- **Điểm cá nhân luôn đứng ngay trước Điểm lớp**. Không hiển thị xếp loại.
- Trước `BatDauLop` chỉ có danh sách và tiến độ SV xác nhận: ẩn điểm, trạng thái/bộ lọc LT chấm, nút mở chi tiết và nút chốt. Không chỉ khóa nút trong khi vẫn tải dữ liệu điểm phía sau.
- `Chờ LT chấm` chỉ gồm phiếu SV đã xác nhận, LT chưa lưu điểm; tổng cá nhân 0 đã xác nhận vẫn được chấm.
- `Chờ SV xác nhận` phân biệt còn hạn/hết mọi hạn bằng chữ. Không cho LT nhập thay hoặc gợi ý 0 ở các ô lớp.
- Trước chốt dùng tổng LT đã lưu gần nhất. Sau chốt dùng snapshot tổng/nguồn thật; không suy hoàn tất chỉ từ cờ LT đã lưu.
- Hai phiếu cùng 0 phải đọc được khác nhau: **LT chấm** và **Không tự đánh giá**. Trước công bố điểm lớp vẫn có **Chưa chính thức**, kể cả lớp đã chốt.
- GVCN xem cùng cấu trúc theo mốc nhưng không có nút chốt hoặc lưu điểm.

### 4.5 Phiếu chấm điểm lớp · DRL-109

```text
Phiếu chấm điểm lớp                                 [Về tổng quan lớp]
Sinh viên · MSSV | Lớp đánh giá | Khung chấm lớp | Trạng thái
Thông báo gợi ý / khóa / chưa xác nhận theo tình huống
┌─────┬────────────────────────┬────────┬──────────────────┬──────────┐
│ STT │ Tiêu chí và hướng dẫn  │ Tối đa │ Điểm SV đã xác nhận│Điểm lớp│
│ ⌄ Nhóm I…     …/… tiêu chí  │  20,0  │       13,0       │  15,0   │
│ 1.  │ Tiêu chí + hướng dẫn   │   6,0  │        4,0       │ [     ] │
│ …   │ …                      │        │                  │         │
│ Tổng điểm                   │ 100,0  │       60,0       │  71,0   │
└─────────────────────────────┴────────┴──────────────────┴──────────┘
Phản hồi ghi / lỗi / thay đổi chưa lưu                  [Lưu điểm lớp]
```

- Chỉ cột **Điểm lớp** được nhập, đủ điều kiện theo quyền/lịch/xác nhận/chốt.
- LT đủ quyền chấm phiếu chưa lưu: gợi ý từ điểm SV đã xác nhận và hiện **Chưa có điểm lớp được lưu**. Không tự coi gợi ý là điểm đã chấm.
- Đã được LT lưu: mở lại từ điểm lớp đã lưu. GVCN hoặc người chỉ đọc không thấy gợi ý như điểm lớp thật.
- Chưa xác nhận: từng ô cá nhân là `—`, không lộ nháp hoặc lấy tổng 0 đối chiếu để tạo các ô lớp. Chỉ đọc lý do chưa chấm được; từ mốc lớp được xem đúng nội dung phiếu cho phép.
- **Không có Chốt điểm lớp trên phiếu một SV.**

## 5. Bảng tiêu chí và nhập điểm dùng chung

1. Lấy cây của **phiên bản đã ghim**, giữ thứ tự nhóm/tiêu chí/hướng dẫn, không hardcode RL2120 vào production. Mẫu demo RL2120 có 5 nhóm trần 20/25/20/25/10, 16 dòng chấm và 36 hướng dẫn.
2. Đầu bảng xanh theo `DrlChrome.module.css`; hàng nhóm xanh nhạt; nội dung tiêu chí đậm, hướng dẫn bên dưới. Dùng cùng thang chữ/khoảng cách/viền/control M1, không thêm theme hoặc panel tổng riêng.
3. Mỗi nhóm mở mặc định. Nút mũi tên ở đầu hàng nhóm thu/mở toàn nhóm, dùng `aria-expanded`, điều khiển được bằng bàn phím. Tên nhóm, số tiêu chí đã nhập/tổng số, trần và tổng nhóm vẫn thấy khi thu. Thu/mở không đổi điểm hay tự lưu.
4. Chỉ tiêu chí chấm có input. Hướng dẫn không có ô điểm hoặc trần riêng. Nhóm V không tự khóa theo tên vai trò; tư cách chức trách/minh chứng do SV và lớp đối chiếu bên ngoài.
5. Input nhận dấu phẩy hoặc chấm, không âm, tối đa hai chữ số lẻ kể cả số 0 cuối. `2,35` hợp lệ về định dạng; `2,300` sai. Rời ô hiển thị một chữ số đã làm tròn HALF_UP; giữ chuỗi gốc để kiểm và gửi, chỉ đổi dấu phẩy sang chấm. Khi gửi kiểm cả ô chưa blur và nhóm đang thu.
6. Kiểm trần giá trị gốc, làm tròn từng ô một lần rồi kiểm lại trần; cộng chính xác theo từng cột, kiểm tổng nhóm và phiếu. Không clamp, cắt chữ số, đổi expected hoặc dùng tổng hợp lệ giả khi một ô sai. Backend quyết định cuối.
7. Nháp giữ trống; xác nhận SV và LT lưu điểm lớp quy ô trống thành 0. Không yêu cầu SV phải lưu nháp trước xác nhận. Một lỗi chặn toàn lần ghi.
8. Lỗi CELL tại ô; GROUP tại hàng/nhóm; BALLOT tại tổng/feedback. Mở nhóm có lỗi rồi focus vị trí thích hợp; lỗi không có định vị chỉ báo cấp phiếu, không đoán ô từ chuỗi SQL. Giữ nguyên input kể cả giá trị sai.
9. Tổng nhóm ở hàng nhóm, tổng toàn phiếu ở chân bảng. Không lặp tổng ở đầu trang, không panel bên phải, không chia các nhóm thành bước nhập độc lập. Nút ghi chỉ nằm cuối bảng; đây là vị trí theo luồng cuộn, **không là thanh ghi sticky che bảng**.

## 6. Ma trận hai nguồn điểm ở danh sách

| Trạng thái | Điểm cá nhân | Điểm lớp |
|---|---|---|
| Trước khung SV | `—`; không lộ dữ liệu nháp đã bị ẩn | `—` nếu chưa có nguồn hợp lệ |
| Chưa xác nhận, còn hạn kể cả hạn bổ sung | `—`; không dùng tổng nháp | `—`; LT chưa được chấm |
| Chưa xác nhận, hết mọi hạn nhưng chưa chốt | `0,0` + **Hết hạn · Chưa xác nhận** | `—`; chưa tự sinh điểm lớp |
| SV đã xác nhận, LT chưa lưu | Tổng cá nhân đã xác nhận, kể cả `0,0` | `—`, không dùng gợi ý để lấp |
| LT đã lưu, lớp chưa chốt | Tổng cá nhân đã xác nhận | Tổng lần LT lưu hợp lệ cuối + **Chưa chính thức** |
| Sau chốt, nguồn LT chấm | Giữ tổng cá nhân thật | Tổng snapshot + **LT chấm**; chưa công bố vẫn **Chưa chính thức** |
| Sau chốt, nguồn không tự đánh giá | `0,0` + **Chưa xác nhận** | `0,0` + **Không tự đánh giá**; không sửa cờ xác nhận hoặc tạo ô 0 giả |
| Đã công bố | Dữ liệu lịch sử được cấp quyền | Nguồn lớp lịch sử được cấp quyền; bỏ **Chưa chính thức** |

Ma trận này không mở quyền đọc trước mốc. Riêng vùng Lớp trước `BatDauLop` ẩn hẳn các cột điểm. Không hiển thị xếp loại ở hai bảng hoặc thay xếp loại bằng điểm cuối CTSV; điều chỉnh/kết quả cuối thuộc luồng sau.

## 7. Ba hộp thoại đã chốt

### Xác nhận tự đánh giá của SV

```text
Xác nhận tự đánh giá?
Tổng tự chấm: 76,0 / 100,0
Sau xác nhận, bạn không thể sửa điểm cá nhân.
                                  [Quay lại sửa] [Xác nhận]
```

Không có checkbox cam kết hoặc câu đếm/cảnh báo ô trống trong dialog này theo lựa chọn người dùng. Quy tắc ô trống thành 0 vẫn giữ ở xử lý điểm.

### Rời phiếu có thay đổi chưa lưu

```text
Rời phiếu?
Các thay đổi chưa lưu sẽ bị bỏ.
                   [Tiếp tục chỉnh sửa] [Bỏ thay đổi và rời]
```

Không có Lưu và rời. Nút quay lại/menu/chuyển phiếu trong app phải qua cảnh báo; F5/đóng tab dùng cơ chế cảnh báo trình duyệt nếu hỗ trợ, không hứa giữ input qua reload. Không đưa nháp vào localStorage để né mất dữ liệu.

### Chốt toàn lớp của LT

Hộp thoại **ở giữa màn hình**, kế thừa ModalDialog M1, không là drawer chi tiết. Hiện lớp–đợt đang chốt, sĩ số, số LT đã chấm, số chưa tự đánh giá đã hết hạn, cảnh báo khóa không hoàn tác; danh sách blocker có tên/MSSV và lý do.

- Có SV đã xác nhận nhưng LT chưa lưu đủ điểm hợp lệ → chặn, cho mở đúng phiếu được phép để xử lý.
- Có SV chưa xác nhận còn hạn → chặn, không có nút chấm thay hoặc cấp hạn cho LT.
- Hết `KetThucLop` vẫn được chốt từ `BatDauLop` khi đủ điều kiện; thiếu điểm LT cần CTSV kéo dài lịch, không tự mở quyền sửa.
- Chưa đủ điều kiện: nút chốt disabled, lý do nằm ngay trong dialog. Đủ điều kiện: **Quay lại / Chốt điểm lớp**; chỉ LT có quyền hiện hành được thực hiện.
- Trong lúc ghi, khóa các nút và thao tác đóng dialog; không phát lệnh thứ hai. Chỉ đóng dialog sau khi nhận kết quả phù hợp. Backend kiểm lại toàn lớp trong giao dịch; đọc trước ở UI không bảo đảm chốt sẽ thành công.
- Thành công khóa điểm/xác nhận/danh sách/hạn, cập nhật tổng và nguồn/bộ đếm sau đọc lại. Lỗi không hiển thị chốt một phần, không tự phát lại.

## 8. Trạng thái, dữ liệu chưa lưu và phục hồi

| Tình huống | UI và hành động |
|---|---|
| Loading lần đầu | StatePanel/skeleton; đợi quyền và dữ liệu trước nút ghi, không lóe điểm cũ. |
| Empty | Phân biệt chưa có phiếu/lớp với không có kết quả lọc. Chỉ trường hợp lọc mới có Xóa bộ lọc; không mời tạo đợt hoặc tự thêm phiếu sai quyền. |
| Lỗi đọc | Không biến thành danh sách rỗng. Thử lại đúng vùng, giữ lựa chọn hợp lệ. |
| Trước giờ | SV xem mẫu với điểm ẩn; LT/GVCN chỉ danh sách/tiến độ xác nhận. Lịch theo giờ máy chủ, hiển thị giờ Việt Nam. |
| Đã lưu toàn ô trống | Vẫn là Đã lưu nháp, tổng nháp 0; khác Chưa lưu có tổng chưa tồn tại. |
| Đã xác nhận | Cá nhân chỉ đọc, hiển thị thời điểm thật; không mở lại bằng gia hạn. |
| Đang ghi | Chặn gửi lặp ở mọi đường kích hoạt; giữ form/input ổn định; không báo success hoặc chuyển bước sớm. |
| Lỗi ghi/validation | Giữ input, feedback nhìn thấy sau khi đã cuộn; mở/focus lỗi có định vị; không đổi nhãn thành đã lưu. |
| **Đang nhập thì hết hạn, còn quyền đọc** | **Giữ nội dung local đang nhập**, khóa lệnh ghi; hiện **Thay đổi chưa lưu** và **Các thay đổi chưa lưu chưa được ghi nhận**. Nội dung không được đồng bộ vào tổng đã lưu của danh sách. Không coi thành một nháp đã lưu mới. |
| Được cấp hạn/kéo dài khung sau đó | Kiểm lại trạng thái, quyền và bản lưu hiện hành; giữ input local nếu còn được đọc và đủ điều kiện. Nếu tab khác đã lưu thì cho đối chiếu, không tự ghi đè. Chỉ gửi khi người dùng bấm lại thao tác hợp lệ. |
| Mất quyền ghi nhưng còn quyền đọc | Giữ phần chưa lưu với nhãn đúng, bỏ thao tác ghi. Không đồng nhất lỗi hết hạn với mất quyền đọc. |
| **Mất quyền đọc / bị thay khỏi phân công** | **Che nội dung và dọn vùng dữ liệu không còn quyền đọc**; không giữ điểm dưới lớp thông báo có thể đóng. Tuân thủ `authzAction` và làm mới quyền qua cơ chế chung. |
| Tab khác xác nhận/chốt/công bố | Từ chối lệnh mới theo server; đọc lại trạng thái được phép. Phần local chưa ghi không được trình bày như bản đã xác nhận/chốt, không tự mở lại ghi. |
| Mất phản hồi lệnh ghi | Chưa được gọi là thất bại hay thành công chắc chắn; khóa gửi lặp, kiểm tra trạng thái đã lưu trước khi cho quyết định ghi tiếp. Không suy thành công chỉ vì tổng điểm trùng. |
| Đã nhận thành công, đọc lại lỗi | Giữ thông báo đã ghi, chỉ cho **Thử đọc lại**, không sinh lệnh ghi mới. Đừng trộn điểm nhập mới vào dữ liệu đã lưu cũ. |
| Phản hồi đọc cũ/đổi nhanh phiếu | Hủy hoặc bỏ response không thuộc ngữ cảnh hiện tại; không ghi đè phiếu mới hoặc hiện tên mới cùng điểm cũ. |
| Sau chốt | Chỉ đọc điểm/snapshot; phân biệt LT thực sự chấm và hoàn tất sau chốt. Chưa coi là đã lập hồ sơ hoặc công bố. |
| Sau công bố | Lịch sử chỉ đọc theo quyền; không còn nút ghi hoặc nhãn Chưa chính thức. |

`400` lỗi điểm/validation gắn đúng cấp; `409` đã xác nhận/chốt phải đọc lại; `403` xử lý theo nguyên nhân và `authzAction`; `404` không tiết lộ đối tượng. Giữ ProblemDetail/traceId an toàn, không hiển thị SQL, token, URL nội bộ hoặc chi tiết nháp người khác.

## 9. Responsive và khả năng tiếp cận

| Viewport | Cách trình bày |
|---|---|
| **1920×1080** | Dùng AppShell M1; nội dung phẳng, bảng là trọng tâm. Header/ngữ cảnh gọn; đủ cột khi không gian cho phép. Trang form/bảng co giãn theo style M1; không tạo panel tổng hoặc sidebar nghiệp vụ khác. |
| **960×540** | Không sửa AppShell để ép nội dung. Thanh thông tin/filter xuống dòng khi cần; bảng cuộn ngang cục bộ. Dùng một luồng cuộn dọc nội dung chính; dialog giới hạn chiều cao viewport, body dialog cuộn, footer thao tác truy cập được. |
| **390×844** | **Giữ nguyên cột bảng, cuộn ngang trong wrapper**, không đổi tiêu chí thành thẻ. Nhãn kéo ngang rõ; tiêu đề/filter/ngữ cảnh xếp theo chiều rộng. Không tràn ngang toàn trang. Input tối thiểu 16px, vùng bấm ≥44px. Nút ghi vẫn cuối bảng theo luồng, không dựng thanh nút nổi mới. |

- Không cắt mất hướng dẫn; tên SV/đợt/tiêu chí dài xuống dòng hoặc có đường xem đầy đủ. MSSV là chuỗi, giữ số 0 đầu.
- Đầu bảng có `scope`, input có label/giới hạn/lỗi liên kết; số điểm/ngày giờ dùng tabular numerals. Màu trạng thái luôn kèm chữ.
- Thu/mở nhóm, tab, nút và dialog dùng được bằng bàn phím. Dialog focus nằm trong hộp thoại, Escape đóng khi không busy và trả focus về trigger hợp lệ; khi trigger mất do trạng thái khóa, chuyển focus về vùng kết quả rõ ràng.
- Không mặc định focus/scroll về đầu khi nhận lỗi mạng; feedback sau cuộn phải trong viewport. Lỗi có vị trí mới điều hướng focus tới ô/nhóm.
- Tôn trọng reduced motion, không thêm thư viện UI/animation/store/ảo hóa chỉ để triển khai bản này.

## 10. Tái sử dụng và phân trang

| Thành phần | Tái sử dụng cho |
|---|---|
| AppShell, registry quyền, Auth client/AuthzStore | Vùng Cá nhân/Lớp đúng menu và direct URL; không dùng actor selector trong sản phẩm. |
| Token `--ed-*`, DrlChrome, style bảng/nhóm M1 | Toàn bộ màn hình, giữ đầu bảng xanh và filter nền trắng. |
| CriteriaTable / CriteriaGroup / ScoreCell | Hai phiếu, dùng biến thể cột/đọc/ghi theo quyền; logic gợi ý thuộc trang nghiệp vụ. |
| StatusTag, NoticeBanner, StatePanel | Trạng thái, phản hồi, empty/error/loading/chỉ đọc. |
| SearchBox, SegmentedControl, EditorialTabs | Tìm kiếm, lọc danh sách SV, Hiện hành/Lịch sử. |
| ModalDialog | Ba dialog đã chốt; consumer điều phối lệnh, primitive không gọi API ĐRL. |
| PaginationBar và formatter M1 | Phân trang danh sách đúng response và định dạng vi-VN. |

Dùng state cục bộ/cha gần nhất; không thêm lớp trung gian hay global store trước khi có nhu cầu thực. Pagination chỉ khi tập trả về cần, kế thừa control M1 và giới hạn API (size 1–100, mặc định 20); nếu dùng danh sách lựa chọn 10/20/50 như M1 thì từng giá trị phải được endpoint hỗ trợ. Không dựng sort/filter toàn bộ trên một trang, không tải điểm chi tiết hàng loạt, không lấy bộ đếm từ số dòng đang xem. Bộ lọc/DTO cụ thể của DRL-109 phải được công bố trước khi nối API. Demo sáu SV không tự chứng minh phân trang hoặc tải thật.

Production dùng `PaginationBar` M1 với lựa chọn 20/50/100. Ở trang đầu, tập lọc có tối đa 20 kết quả thì ẩn phân trang và chọn số dòng; trên 20 vẫn giữ chọn số dòng kể cả khi đang xem gộp 50/100. Áp dụng cho phiếu cá nhân, lớp được giao, roster và blocker. Nếu URL/trang đang xem không còn dữ liệu thì cho **Về trang đầu**, không hiện bộ đếm trang bị ép về trang hợp lệ như thể đã tải các dòng đó. Trang blocker rỗng nhưng tổng blocker còn lớn hơn 0 không được báo đã đủ điều kiện chốt.

## 11. Chờ contract trước triển khai chức năng thật

| Việc cần hoàn thiện | Ranh giới đã rõ |
|---|---|
| **Đồng bộ UI trong personal.md §5** | Cột Tối đa riêng; mobile giữ cột/cuộn ngang; bỏ câu cảnh báo ô trống trong dialog SV. Không đổi phép tính hoặc quyền. |
| **Hai tổng cho danh sách SV** | `selfTotal` theo nguồn hợp lệ; thêm dữ liệu tổng lớp tối thiểu theo quyền và trạng thái để đáp ứng 109.3. Hợp đồng cá nhân hiện chưa trả điểm lớp. Chốt endpoint/DTO, không lấy từ API dành LT hoặc trì hoãn yêu cầu này sang 117. |
| **API lớp DRL-109** | Danh sách lớp, tiến độ toàn lớp, danh sách phiếu, chi tiết cây/điểm đã che nháp, lệnh lưu đúng cột, điều kiện và lệnh chốt. Chốt `allowedActions`, lỗi theo phiếu/nhóm/ô, bộ lọc/phân trang và shape blocker được cấp quyền. |
| **Kiểm quyền, thời gian, đồng thời và lỗi** | Backend kiểm mỗi request/commit; theo quy tắc lần lưu hợp lệ cuối. Cá nhân hiện không có If-Match hoặc Idempotency-Key. Không tự áp token phiên bản của đợt cho phiếu; header chốt theo contract thực tế. |
| **Route, read model và hồi quy tích hợp** | Dùng public entry của feature/registry sẵn có, pin URL chi tiết để back/refresh hoạt động. Mọi thay đổi Shared/Auth/Foundation ngoài phạm vi cần phối hợp owner; không sửa để làm demo giống app. |

Đây là công việc contract/triển khai, không phải yêu cầu duyệt lại các lựa chọn UI đã chốt. Nếu phát hiện dữ liệu/luật không thể đáp ứng bố cục thì đưa đúng xung đột và phương án nhỏ nhất để người dùng quyết định.

## 12. Tiêu chí nghiệm thu UI theo task

| Mã | Điều kiện đạt |
|---|---|
| UI-108-01 | Đúng danh sách phiếu của chủ thể, hai tab M1 đúng vòng đời và bàn phím; không thấy DRAFT hay phiếu khác qua URL. Một phiếu hiện hành dùng khối thông tin gọn; nhiều phiếu/lịch sử dùng bảng. Giữ hai tổng theo giai đoạn 108/109, không có xếp loại. |
| UI-108-02 | Một bảng đầy đủ cây đã ghim, thu/mở giữ input, đúng thứ tự cột/tổng/nút, gợi ý 90/nhóm V theo mẫu. |
| UI-108-03 | Lưu nháp giữ trống, mở lại lần hợp lệ cuối; chưa lưu khác đã lưu toàn trống. Xác nhận trực tiếp, dialog đúng câu chữ, khóa sau xác nhận. |
| UI-108-04 | Điểm dấu phẩy/chấm, raw tối đa hai chữ số lẻ, HALF_UP, vượt trần ô/nhóm/phiếu và ô chưa blur; một lỗi giữ toàn form và focus đúng. |
| UI-108-05 | Trước giờ/hết hạn/hạn bổ sung, đang nhập→hết hạn, gia hạn và thu hồi quyền đọc đúng mục 8; nội dung chưa lưu không thành điểm thật. |
| UI-109-01 | Danh sách lớp/phân công/mốc đọc LT và GVCN đúng; trước khung chỉ roster/tiến độ SV, không leak điểm qua payload/filter/sort/count. |
| UI-109-02 | Bảng SV có Điểm cá nhân ngay trước Điểm lớp; tìm/lọc/đếm/paging đúng phạm vi; back giữ ngữ cảnh. Không hiển thị xếp loại. |
| UI-109-03 | Chỉ LT ghi phiếu SV đã xác nhận trong khung, gợi ý chưa lưu tách điểm thật, lần sau dùng điểm LT đã lưu. GVCN chỉ đọc; LT tự chấm không lộ nháp. |
| UI-109-04 | Sau LT lưu, SV thấy tổng lớp mới nhất tại danh sách và nhãn Chưa chính thức mà không phải F5 để chữa state cũ. |
| UI-109-05 | Chốt chỉ ở Tổng quan, dialog giữa màn hình, blocker rõ; sau hạn lớp vẫn chốt nếu đủ. Thất bại không báo khóa một phần. |
| UI-109-06 | Sau chốt khóa điểm, đúng tổng/nguồn; hai nguồn 0 riêng; số LT đã chấm tách số hoàn tất sau chốt. Không tự thêm hồ sơ/PDF/công bố. |
| UI-SHARED-01 | Mọi màn hình có loading/empty/error/đọc/khóa/thu hồi, chặn lặp và response cũ; mất phản hồi xác minh trước ghi tiếp, lỗi đọc lại sau success chỉ đọc lại. |
| UI-SHARED-02 | Kiểm tương tác và ảnh thực ở 1920×1080, 960×540, 390×844; không tràn ngang toàn trang, kéo bảng tới cột điểm được, nút cuối truy cập được, keyboard/dialog/focus đúng. |

### Bộ ca trình duyệt bắt buộc khi triển khai

- SV A/B và LT/GVCN đúng/sai lớp; LT kiêm SV; DRAFT/direct URL; phân công/quyền đổi khi đang mở phiếu.
- Chưa lưu/nháp toàn trống/nháp có điểm/xác nhận 0; xác nhận không lưu trước; lần LT lưu 0; nguồn không tự đánh giá 0 sau chốt.
- Trước khung SV/lớp; thời điểm đúng bằng hạn; gia hạn chồng khung LT, hủy/rút hạn, đang gõ thì hết hạn; còn quyền đọc khác bị thu hồi quyền đọc.
- Rời phiếu chưa lưu: ở lại/bỏ; back/forward/refresh đúng route; chuyển nhanh hai phiếu không trộn dữ liệu; giữ trạng thái lọc và paging.
- Lỗi từng ô/nhóm/phiếu, backend lỗi sau cuộn, nhóm đang thu có lỗi, ô chưa blur, nhiều chữ số lẻ và trần lẻ cũ sau làm tròn.
- Hai tab lưu cùng phiếu, lưu nháp đua xác nhận, LT lưu đua chốt, chốt đua SV xác nhận/đổi hạn và mất quyền. Test UI không thay chứng minh transaction/rollback ở Backend và SQL thật.
- Lưu thành công → đọc lại lỗi; mất phản hồi ghi trước/sau commit; không tự gửi lại hoặc đổi thông báo thành thất bại chắc chắn. Trạng thái chi tiết, dòng danh sách, bộ đếm và capability khớp sau ghi.
- Danh sách vượt một trang, tên tiếng Việt dài, MSSV có 0 đầu, viewport thấp và mobile kéo ngang; dialog có nhiều blocker và bàn phím focus không thoát.

## 13. Bàn giao và bằng chứng

Thực hiện đúng task được giao; DRL-108 và DRL-109 vẫn theo trạng thái trong Plan. Chạy build/unit/frontend browser và kiểm Backend/SQL theo tác động và Development; SQL chỉ trên đích test được phép, benchmark chỉ khi được giao. Phân biệt REAL/STUB/MOCK/SIMULATED theo từng lớp. Ghi lệnh/cwd/HEAD/profile/DB, số chạy/fail/error/skip và giới hạn vào hồ sơ cổng hiện có.

Demo có bộ kiểm và ảnh tại [hướng dẫn chạy](README.md#kiểm-tra-lại); chúng chỉ xác nhận bản mẫu đã được kiểm trong phạm vi mô phỏng. Các ca chưa nối tích hợp không được đánh dấu nghiệm thu. Lỗi accessible name của link logo AppShell là lỗi nền đã được báo riêng, không tự sửa Shared trong lượt phác thảo và không tuyên bố toàn trang đạt WCAG.

**Điểm bắt đầu cho người triển khai:** đọc Plan và contract → đọc mục 3–9 của bản này → mở năm màn hình demo và tình huống liên quan → chốt các mục contract ở §11 → triển khai đúng task → đối chiếu các mã nghiệm thu §12. Không sao chép bộ chọn actor/scenario hoặc dữ liệu hardcode từ prototype vào ứng dụng.
