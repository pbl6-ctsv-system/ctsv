# Giao diện Học bổng CTSV

Phạm vi: KKHT, HB Tài trợ và biểu mẫu do Học bổng quản lý. Kế thừa nhận diện DUT,
Shared UI kit và token hệ thống; không quy định lại giao diện MGHP, SHCN hay AppShell.
Đây là nguồn quyết định giao diện hiện hành của module; các kế hoạch UI cũ chỉ dùng truy nguyên.

## Mục tiêu và thứ tự đọc

Phục vụ SV tìm/nộp/theo dõi hồ sơ; CV cấu hình, đối chiếu và xử lý nhiều hồ sơ;
PP/PHT kiểm tra hoặc ký đúng tài liệu. Mỗi màn đọc theo thứ tự:
ngữ cảnh → bước/trạng thái → bộ lọc/tác vụ → dữ liệu → phân trang hoặc việc tiếp theo.
Không dùng thẻ trang trí thay bảng so sánh, không suy ra hoàn tất từ việc đã mở màn.

Danh sách sử dụng hết chiều rộng. Nội dung đọc giới hạn khoảng 75–85ch; form dài dùng
hai cột khi đủ chỗ, một cột khi hẹp. Modal giữ tiêu đề và chân tác vụ, chỉ cuộn phần nội dung.
Giữ URL, Back, focus return, guard chưa lưu và khả năng phục hồi thao tác.

Modal xác nhận ngắn dùng compact 460px hoặc regular 580–600px; hồ sơ/form vừa dùng 820px;
bảng đối chiếu/PDF dùng tối đa 1040px, hồ sơ dài kế thừa Shared xl tối đa1200px.
Biểu mẫu dùng editor tối đa1000px (danh sách trường210px), xem trước820px, xác nhận520px;
chỉ phần nội dung cuộn, tiêu đề/chân nút giữ trên vùng nhìn. Bản phát hành ẩn nút sửa trường. Tất cả bị giới hạn theo vùng nhìn thực tế, kể cả CSS zoom; PDF cuộn trong viewer.
Không tăng chiều cao nút để lấp ô trống hoặc ép nội dung dài vào modal xác nhận nhỏ.

## Cấu trúc các luồng hiện hành

- Đợt KKHT và workflow HBTT dùng thanh tab trượt ngang gọn, số cạnh tên bước và gạch chân chuyển động.
  KKHT giữ Tổng quan dạng chữ và các số1–5, không dùng các ô thẻ lớn; giữ link/tab và Back.
- Tổng quan KKHT gộp Chuẩn bị và chạy xét / Hội đồng và kiểm tra trong một khung hai cột,
  một hàng tiêu đề và ba hàng bước. Nút cùng hàng tên bước; màn hẹp xếp một cột. Hoàn tất lấy từ dữ liệu:
  phạm vi còn hợp lệ, quỹ đã chốt còn khớp, run có kết quả hoàn tất, có bản xuất, có phiên Hội đồng,
  PP đã xác nhận. Vòng tròn hoàn tất nền xanh DUT/số trắng; chưa đủ căn cứ giữ viền.
- Danh sách gom bộ lọc, bảng và phân trang trong một vùng nội dung; popup chọn kỳ không bị clipping.
- Modal hồ sơ HBTT dùng inspector SV bên trái, hồ sơ/tác vụ bên phải; khi hẹp hoặc mở tác vụ nhập
  chuyển một cột. Giữ các panel có state, không remount để đổi hiệu ứng hoặc bố cục.
- Form ngắn xếp hai trường mỗi hàng khi đủ chỗ; tệp/nội dung dài/nhóm lựa chọn dùng cả hàng.
- Danh mục thông báo cho SV trình bày tiêu đề, hạn nộp, giá trị và CTA theo hàng khi đủ chỗ;
  màn hẹp đọc tuần tự. Không thêm summary hoặc số đếm mà API chưa cung cấp.

## Ngôn ngữ hình ảnh

- Màu xanh DUT `#075794` dành cho hành động chính và lựa chọn hiện hành. Nền làm việc
  `#f7fafd`, mặt nội dung trắng, chữ `#243746`, chữ phụ `#5f7283`, đường phân cách `#d7e3ee`.
- Thành công `#2f6b4f/#e8f2ec`, cảnh báo `#8a5700/#fff3d9`, lỗi `#8d392a/#fff0ed`.
  Trạng thái luôn có chữ; màu không thay thế quyền hoặc điều kiện nghiệp vụ.
- Một hành động chính trong mỗi tác vụ; hành động phụ dùng viền/nền nhẹ. Không gán
  một màu riêng cho tải xuống, sửa và ký. Xóa/bỏ thay đổi và xóa lọc giữ đỏ phù hợp mức độ.
- Font hệ thống hiện có; tiêu đề trang 28px (24px khi hẹp), mục 18px, nội dung 14px, nhãn 13px.
  Bảng SV dense giữ 12px; tiền dùng tabular numerals và căn phải tại cột số liệu.
  Hàng tiêu đề cột dùng xanh theme hệ thống, chữ trắng, áp dụng cả modal và cột sticky; giữa các cột có đường trắng 1px/28% ở header, nối xuống body bằng xám xanh nhạt 1px trên nền trắng (owner26/12).
- Nhịp khoảng cách 4/8/12/16/24/32px; bo control 6px, vùng nội dung 8–12px.
  Dùng khoảng cách và đường phân cách trước khi thêm panel. Không glass/gradient/shadow trang trí.
- Control desktop tối thiểu 36px, không cố định chiều cao khi chữ xuống dòng;
  trên màn hẹp hoặc coarse pointer, vùng bấm tối thiểu 44×44px.

## Thành phần và phản hồi

`HocBongPageHeader`, `HocBongButton`, `HocBongStatus`, `HocBongFeedback`,
`HocBongHint`, vùng bảng và các dialog kế thừa Shared kit là các điểm dùng lại.
Lỗi cùng nút thử/đối chiếu hiện ngay trong ngữ cảnh, kể cả native modal; không đẩy
recovery ra toast nằm ngoài modal. Tooltip hỗ trợ hover, focus và Escape; không chứa
hướng dẫn thiết yếu hoặc điều khiển tương tác. Nội dung quan trọng luôn đọc được trực tiếp.

Motion chỉ phản hồi và giữ liên tục: nút đổi trạng thái 120ms, chỉ báo tab 180ms,
dialog vào 160ms; cùng easing giảm tốc. Không animation hàng loạt khi tải danh sách,
không đổi key/remount chỉ để chạy hiệu ứng, không chờ animation mới cập nhật nghiệp vụ.
Reduced motion bỏ dịch chuyển và giữ phản hồi màu/focus tức thời.

## Ranh giới nghiệp vụ

KKHT giữ kiểm tra PP, ký biên bản CV→PP→PHT và danh sách PP→PHT.
HBTT giữ Hội đồng/điều chỉnh, biên bản CV→PHT và danh sách PP→PHT.
Không đổi capability, CAS/ETag, idempotency/recovery, phiên bất biến, biểu mẫu phát hành,
nguồn tiền, PDF/hash/vùng ký hoặc logic công bố. Các mở rộng cần API phải chờ owner chốt.

## Điền nhanh, lọc và sắp xếp

- Thẻ gợi ý nằm ngay dưới trường hoặc cụm trường, tối đa bốn lựa chọn, có nhãn nguồn.
  Chỉ lấy danh mục đã tải đúng phạm vi hoặc lịch sử của chính hồ sơ; không lưu thêm PII.
  Bấm thẻ chỉ cập nhật bản nháp, không gửi/lưu hoặc thay dữ liệu người dùng đang nhập.
  Không suy ra binding biểu mẫu từ nhãn, không gợi ý kết luận duyệt hoặc số tiền chưa có căn cứ.
- Bộ lọc dùng API hiện có cho danh sách phân trang, tổng số cùng bộ lọc. Danh sách đã tải
  đầy đủ được lọc trước phân trang. Có nút Xóa bộ lọc đỏ nhẹ trong cùng hàng điều khiển.
- Cột có thể sắp xếp dùng nút ngay header: tăng → giảm → thứ tự gốc, có aria-sort,
  focus bàn phím và chỉ báo mũi tên. Tiền so sánh thập phân chính xác, giữ dấu; null ở cuối.
  Chỉ sắp xếp khi đã nhận đủ tập dữ liệu. Không xếp lại một trang rồi coi là toàn danh sách.
- Sort/filter chỉ đổi góc nhìn. Thứ tự snapshot/xếp hạng, tổng báo cáo, căn cứ sổ năm,
  phạm vi xuất và quyết định lưu theo applicationId không đổi. Lỗi trường bị ẩn phải đưa
  người dùng về đúng dòng. Mở rộng tìm/sort API nằm trong đề xuất chờ owner chốt.

HB Tài trợ dùng một khoảng cách 20px sau header (16px khi hẹp), bỏ padding cuối header
cộng dồn với gap trang; tiêu đề và mô tả cách 6px. Áp dụng danh mục, hồ sơ, workflow,
sổ, báo cáo, trang sinh viên và hàng đợi ký HBTT; không đổi header của KKHT hoặc module khác.

## Bộ lọc Báo cáo và Sổ HB Tài trợ

- Năm học chọn trong popup bảng năm, có phím mũi tên và chuyển khoảng năm; không bắt gõ định dạng.
  Mặc định Tất cả năm học. Đồng hồ chỉ định vị khoảng năm đang mở, không tự chọn năm xét.
  Bảng năm là công cụ chọn khoảng thời gian, không phải danh sách các năm đã có dữ liệu;
  giữ khả năng tra sổ nhập tay không gắn với thông báo học bổng.
- Báo cáo chọn năm/học bổng là áp dụng ngay. Học bổng dùng combobox tìm không dấu, Enter chọn;
  chọn học bổng điền năm tương ứng, đổi năm bỏ lựa chọn học bổng không còn khớp.
  Danh mục metadata tải50/lần khi cần tìm hoặc cuộn; không dùng danh mục một trang làm toàn bộ kết quả.
- Sổ tìm từ khóa sau300ms hoặc Enter ngay, chờ ghép chữ tiếng Việt kết thúc;
  có xóa riêng từ khóa, bỏ từng chip và Xóa bộ lọc đỏ nhẹ. Tổng và phân trang vẫn theo server.
- Popup học bổng rộng đúng khung điều khiển (gồm biểu tượng/nút xóa). Đo từ anchor,
  không lấy kích thước popup làm đầu vào cho vòng ResizeObserver. Cuộn lựa chọn chỉ cuộn list,
  không gọi scrollIntoView theo hover hoặc kéo cả viewport. Giữ một phía gắn với anchor khi nội dung đổi.
- Popup năm có kích thước riêng đủ12năm; tất cả popup giới hạn viewport và hỗ trợ zoom/reduced motion.
  Escape trả focus, Tab/nhấn ra ngoài đóng, chọn xong focus về ô; có loading/error/retry trong đúng popup.
- Phân biệt chưa có bản ghi với không khớp bộ lọc và có lối xem tất cả. Gắn dữ liệu đọc với
  tài khoản/thế hệ phiên/bộ lọc/trang; phản hồi cũ không được thay kết quả đang xem. Không đổi API/quyền/ghi sổ.


## Tương tác, modal và biểu đồ KKHT — 26/12/2026

- Giữ giao diện sáng theo DUT. Impeccable dùng chế độ Operate; UI UX Pro Max đối chiếu thao tác
  và khả năng truy cập. Animate UI áp dụng quy tắc CSS cho component tùy biến, mức nhẹ/nhanh
  do owner chọn; không thêm runtime, codemod hoặc thay Shared kit của MGHP/SHCN.
- Nút chính giữ chữ cho lưu/gửi/ký/công bố. Tác vụ lặp ở từng dòng dùng icon gọn, nền trong suốt,
  tên truy cập và tooltip rõ; tác vụ xóa có màu đỏ. Không đổi quyền từ cách trình bày nút.
- Nút xử lý có aria-busy, khóa kích hoạt lặp và giữ chiều rộng. Scale nhấn .97 chỉ ở normal motion.
  Hộp thoại mở trong160ms; đóng vẫn giải phóng focus ngay, không trì hoãn lệnh vì hiệu ứng.
- Thanh quy trình có mũi tên khi cần cuộn ngang. Cuộn không chọn bước; hình học dựa chiều rộng
  nội dung thật để tránh vòng lặp hiện/ẩn nút. Giữ số bước, URL, Back và guard chưa lưu.
- Modal vẫn theo kích thước nội dung hiện hành: xác nhận/md, form dài/xl, PDF/wide có chiều cao
  giới hạn. Header/footer cố định, body cuộn ổn định; nút footer tự xuống hàng khi hẹp. Input,
  select, textarea có viền/bo góc thống nhất; touch44px/font16px. Tooltip phía sau modal
  không được chặn Escape hoặc nổi lên trên tác vụ hiện tại.
- Biểu đồ cột SVG có viewBox, lưới/nhãn trục, cột bo góc, chú giải bật/tắt từng chuỗi bằng
  aria-pressed, tooltip đủ các giá trị cùng mốc và bảng sr-only chứa dữ liệu chính xác. Giữ
  so sánh quỹ toàn nhóm với tiền cấp theo bộ lọc; trục học kỳ/đợt dùng dữ liệu báo cáo hiện có.
- So sánh nhóm là biểu đồ tĩnh tối đa8 dòng mỗi trang, theo từng nhóm/học kỳ thực có trong bộ lọc.
  Không có cụm Phát/Dừng, thanh thời gian hay tốc độ. Màu ổn định theo ID; nhãn trong/ngoài
  thanh theo độ rộng; toàn bộ dữ liệu có bảng sr-only. Không nội suy hoặc bịa số liệu thiếu.
- Số tiền giữ BigInt theo12chữ số thập phân; Number chỉ dùng cho tọa độ giới hạn.
- Bộ lọc thống kê: hàng đầu năm học–học kỳ–đợt xét, hàng sau khóa–khoa–nhóm–CTĐT.
  Bốn màn ký dùng năm học và trạng thái ký thực có. Kết quả KKHT đã công bố và báo cáo
  HBTT chỉ có năm học/từ khóa. Sổ đã nhận dùng năm học/từ khóa/loại Khoản cấp hoặc Điều chỉnh.
  Mọi lọc áp dụng ở API trước phân trang, tổng đếm/tổng tiền dùng cùng điều kiện.
- Hai ô tìm kiếm báo cáo/sổ dùng nhập thường, debounce300ms và chờ IME; bỏ gợi ý học bổng.
  Xóa bộ lọc dùng biểu tượng phễu+x, nền đỏ nhạt, vị trí sát bộ lọc, trạng thái tắt trung tính.

- Nút mở nội dung hồ sơ/tài liệu/biểu mẫu/biên bản dùng FileText (tái dùng Shared Icon file).
  Riêng căn cứ ở bảng Chạy xét và lịch sử giữ chữ Xem, không icon. Cột thao tác Hội đồng
  co theo hai icon, khoảng96px desktop/112px touch, không giữ min-width200px.

## Thu gọn màn làm việc — owner27/12/2026

Thống kê mặc định giữ Năm học/Học kỳ/Đợt xét; disclosure giữ giá trị bốn lọc phụ và báo số lọc
đang áp dụng. Đợt xét tối đa320px; ba biểu đồ cùng hàng khi rộng, hai cột ở cỡ vừa, một cột khi hẹp.
Các control cùng hàng trong bộ lọc cao44px và căn đáy; hẹp thì xuống hàng, không ép cắt nội dung.

HBTT chưa mở workflow dùng tổng quan công việc, không bảng SV. Thẻ tiến độ đọc tổng từ API,
Năm học/Học bổng độc lập; chọn một học bổng khi nhiều nơi có hồ sơ cùng tiến độ trước khi đi nhanh.
Chưa dùng thẻ theo thời gian. Danh sách SV và các tác vụ hồ sơ vẫn ở workflow của từng học bổng.

Các tab peer của HB dùng HocBongTabs opt in indicator vào Shared EditorialTabs; module khác
không tự đổi. Gạch chân chỉ animate transform180ms, đo theo hình học hiển thị và zoom; reduced
motion chuyển tức thời. Thẻ thông báo SV dùng lưới tự co theo cửa sổ thay hàng trải hết chiều ngang.

Modal Tạo nhóm CTĐT dùng regular600px; tiền nhập full chiều rộng cột, font13px desktop/16px mobile. Sửa thành viên vẫn wide; không đổi parser tiền hoặc guard lưu/đóng.

## Các tinh chỉnh theo owner trong lượt hiện tại

- Thanh trượt đo theo đúng hệ tọa độ của tab, gồm zoom tổ tiên/resize/cuộn; dùng cùng component
  cho tab ngang và workflow. Không suy tiến độ từ tab đã mở. Workflow HBTT tô **xanh dương nhạt**
  (`--color-secondary-bg`, `#eaf2fa`) liền cả khe giữa các bước đã hoàn tất từ căn cứ lưu; gạch chân xanh DUT chỉ tab đang xem.
  Tên học bổng, năm học/nút quay về và thanh bước ghim cùng nhau ở đầu vùng cuộn workflow;
  nền đặc che nội dung bên dưới, modal vẫn ở lớp trên.
  Chốt danh sách → xong1–2; xác nhận Hội đồng →1–3; biên bản đủ chữ ký →1–4;
  danh sách đủ chữ ký →1–5; công bố →1–6. Bỏ panel tiến độ tách rời phía trên.
- Tổng quan hồ sơ HBTT nhóm theo Sơ duyệt / Đối chiếu bản gốc / Kết quả và lưu trữ,
  tiêu đề nhóm ở cột trái trên desktop, thẻ ngang thấp ở cột phải, tối đa hai thẻ/hàng.
  Tên14px, mô tả12px, số24px, padding12–16px. Dùng mũi tên với tên truy cập đầy đủ,
  vùng bấm phủ thẻ có hồ sơ, focus bao quanh thẻ; không lặp chữ Xem hồ sơ trên từng thẻ.
  Bộ lọc nền trắng, hành động Mở quy trình ở cuối hàng; tổng đếm và hướng dẫn ở hàng riêng.
  Thẻ có số >0 dùng nền **vàng nhạt**, số/viền vàng đậm;
  thẻ0 nền thường, vẫn ghi số và không mở danh sách rỗng. Màu nhấn chỉ số lượng công việc.
- Ô tìm kiếm Học bổng có kính lúp và bo thuôn22px. Ô đã có icon/nút xóa giữ một icon duy nhất.
  Hồ sơ và sơ duyệt HBTT bỏ nút Tìm/Xóa bộ lọc, tự tìm250ms có IME guard, Enter áp dụng ngay,
  xóa từ khóa khôi phục phạm vi hiện có; các tab tiến độ tiếp tục lọc/đếm từ server.
- Modal thông báo dùng chiều rộng940px tối đa, nhóm trường gọn; nội dung/điều kiện đặt hai cột
  khi đủ chỗ, một cột khi hẹp. Xác nhận đăng/ẩn và form nhà tài trợ giữ modal ngắn riêng.
  Không mở thêm chức năng xóa thông báo từ yêu cầu tinh chỉnh bố cục.
- Chi tiết hồ sơ HBTT có khối đối chiếu điểm/điều kiện; điểm nguồn hiện tại của kỳ theo ngày nộp
  ban đầu, không biến thành snapshot lịch sử. Thêm ĐTB học tập/ĐRL vào bảng quản lý và sort toàn
  bộ tập lọc trước phân trang. Minh chứng dùng hai icon FileText/download; PDF mở modal riêng,
  dùng viewer chung, Escape giữ hồ sơ cha và trả focus. Không thay điều kiện duyệt hay snapshot.

## Tinh chỉnh thống kê và cấu hình đợt

Tooltip cột xuất hiện trên hoặc dưới toàn vùng vẽ tùy chỗ trống, đo lại khi cuộn/resize;
không phủ lên cột. Focus/Escape và bảng số chính xác vẫn có. Nhãn thanh nhóm luôn cắt gọn
trong thanh, tên đầy đủ có title/bảng; năm học là chú thích nhỏ dưới biểu đồ, không watermark.
Nút Xuất Excel nằm cạnh tiêu đề bảng chi tiết, dùng đủ dữ liệu theo lọc/sort đang xem, không chỉ trang hiện tại.

Đợt mới còn trống tự chọn đúng Quyết định1414/QĐ-ĐHBK · Phiên1 từ danh mục, tốt nghiệp Không áp dụng,
loại CTĐT Không lọc. Không có đúng phiên thì để người dùng chọn, không tự thế bằng phiên khác.
Không ghi tự động; không ghi đè cấu hình đã lưu hoặc lựa chọn thủ công khi tải lại danh mục.
