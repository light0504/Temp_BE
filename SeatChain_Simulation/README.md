# SeatChain Simulation

Môi trường nghiên cứu độc lập, đặt cạnh `SEP_FA26SE310_BE`. Không đọc/ghi database, API hoặc tài khoản thật. Chỉ dùng dữ liệu giả lập trong bộ nhớ.

## Chạy

Yêu cầu Python 3.11 trở lên. Trên Windows:

```powershell
cd E:\Temp_BE\SeatChain_Simulation
.\start.ps1
```

Hoặc mở `start.bat`. Nếu PowerShell chặn script:

```powershell
powershell -ExecutionPolicy Bypass -File .\start.ps1
```

Mở **http://127.0.0.1:8095**. Đổi cổng bằng `-Port 8096`. Nhấn Ctrl+C tại cửa sổ chạy để dừng. Lần đầu trên máy mới, script tạo `.venv` và cài các phiên bản khóa trong `requirements.lock.txt`.

## Sử dụng

- Chọn kịch bản, số xe ban đầu tại mỗi cơ sở, số ghế, nhu cầu và seed. Bấm **Chạy mô phỏng**.
- Dùng nút phát/thanh thời gian để xem xe sẵn sàng, đang chạy, quay đầu hoặc điều chuyển rỗng. Xe đang chạy không được tính vào kho xe ở đích.
- **Hành khách**: điểm từng người, giờ đăng ký, chặng, ghế được phân. Có thể thêm tối đa 30 yêu cầu và chạy lại.
- **Chuyến xe**: xe, tài xế, giờ đến/sẵn sàng; bấm một chuyến xem việc dùng ghế trên hai chặng.
- **Điểm ưu tiên**: sửa trọng số và khoảng mở đặt chỗ. Mặc định giảng viên/nhân viên 3, sinh viên ưu tiên 2, sinh viên 1. Đây là tham số thử nghiệm, chưa phải công thức đã được kiểm chứng.
- **Sự cố** trong cấu hình: tỷ lệ trễ chuyến và hỏng hóc từ 0 đến 100%, trễ tối đa và thời gian sửa chữa. Mặc định hai tỷ lệ là 0%, trễ tối đa 15 phút, sửa chữa 60 phút.
- **So sánh**: bốn phương pháp trên cùng dữ liệu và chính sách. Không mặc định kết luận Rolling Horizon tốt hơn.
- Xuất toàn bộ kết quả JSON hoặc nhập cấu hình JSON để tái hiện điều kiện thí nghiệm. Giới hạn thời gian bộ giải có thể làm nghiệm khác nhau nhẹ theo máy; seed cố định bảo đảm dữ liệu nhu cầu giống nhau.

## Phương án thuật toán

### CP-SAT và luân chuyển xe

Mỗi xe ghép cố định một tài xế trong mô phỏng này. Một đường đi có thứ tự thời gian gồm chuyến có khách, điều chuyển rỗng và chờ/quay đầu. Điểm xuất phát của đường đi là vị trí và thời điểm sẵn sàng thật của xe. Cung nối chỉ tồn tại khi đủ thời gian di chuyển và quay đầu. Giới hạn 480 phút lái/ngày, tính cả chạy rỗng; chưa mô hình hóa đổi tài xế giữa các xe hoặc đầy đủ luật nghỉ theo ca.

Mỗi chiều có ba điểm theo thứ tự: cơ sở xuất phát, điểm giữa, cơ sở đích. Mỗi ngày có sáu slot 07:00, 09:00, 11:00, 13:00, 15:00, 17:00. Các chuyến ứng viên có độ trễ 0/15/30/... phút trong giới hạn cấu hình và tối đa ba xe song song. Đây là không gian ứng viên hữu hạn, không khẳng định tối ưu trên mọi lịch liên tục.

Biến hành khách của CP-SAT ước lượng ích lợi của phương án nguồn lực, với ràng buộc sức chứa từng chặng. Sau khi chọn chuyến, bộ phân ghế thực hiện first-fit theo chính sách được chọn. Ghế A–B và B–C có thể dùng lại; A–C chiếm cả hai chặng. Mô hình tổng hợp chưa đảm bảo đạt tối ưu đồng thời thứ tự FIFO và sơ đồ ghế cố định; mọi chỉ số hiển thị được tính từ phân ghế thực tế, không dùng số khách ước lượng của solver.

Hàm mục tiêu thử nghiệm: thưởng `100 × điểm − số phút chờ thêm` cho nhu cầu quan sát được trong mô hình; thưởng nhỏ hơn cho nhu cầu dự báo; thưởng mức phục vụ tối thiểu giữa hai chiều; trừ chi phí chuyến và chạy rỗng; thưởng duy trì đề xuất chưa xác nhận. Đây là trọng số chính sách có thể chỉnh, không phải bằng chứng ưu tiên tuyệt đối. Công bằng hiện tính theo hai chiều đi, không phải so sánh mức ưu tiên của từng cá nhân.

### Rolling Horizon và quan sát nhu cầu

Mỗi chu kỳ chỉ dùng yêu cầu có `created_at <= thời điểm hiện tại`. Không truy cập yêu cầu tương lai để ra quyết định. Dự báo xuất phát từ profile kịch bản biết trước, độc lập với nhiễu của nhu cầu thực tế. Phần dự phòng bằng tỷ lệ cấu hình cộng sai số tương đối EWMA của các slot đã đóng; có giới hạn trên. Phần dự báo chỉ hỗ trợ đề xuất xa, không tạo người giả hoặc booking thật.

Chuyến trong khoảng cố định được xác nhận; nếu cần chạy rỗng sớm thì xác nhận từ khi phải bắt đầu điều chuyển. Chuyến đã xác nhận và ghế đã phân được giữ nguyên. Các yêu cầu đủ điều kiện xuất hiện sau vẫn có thể nhận ghế còn trống trước khi xe khởi hành. Mốc mở đặt chỗ áp dụng theo từng giờ xuất phát; lịch dài hạn giảng viên bỏ qua mốc này.

`OPTIMAL` chỉ có nghĩa tối ưu mô hình ở chu kỳ đó. `FEASIBLE` là nghiệm khả thi khi hết thời gian; `UNKNOWN`/không có nghiệm sẽ dùng phương án greedy khả thi và ghi rõ trong nhật ký. Không trình bày fallback là kết quả CP-SAT tối ưu.

### Chính sách phân ghế

- **FIFO mặc định**: người đăng ký trước được xét trước trong số người đủ điều kiện. Điểm không cho phép người đến sau vượt wishlist.
- **Theo điểm — thử nghiệm**: điểm giảm dần, sau đó thời điểm đăng ký và mã yêu cầu tăng dần. Chỉ là thí nghiệm trong môi trường này.
- Mỗi người yêu cầu một chỗ; không chọn ghế. Đã xác nhận thì không bị người ưu tiên cao hơn lấy chỗ.
- Điểm không tự bảo đảm nhóm cao nhất luôn có tỷ lệ phục vụ cao nhất; thời gian mở, địa điểm, chặng, nguồn lực và thời điểm yêu cầu đều ảnh hưởng kết quả.

### Trễ chuyến và hỏng hóc

Mỗi lần chuẩn bị xác nhận một chuyến khả thi có một phép thử hỏng xe. Nếu xe hỏng, không tạo chuyến hay booking mới cho lần thử đó. Xe ở nguyên vị trí sẵn sàng gần nhất và bị khóa đến hết thời gian sửa. Yêu cầu chưa được xếp giữ nguyên để chu kỳ sau tìm nguồn lực khác. Đây là hỏng trước khi nhận hành khách, chưa mô phỏng xe hỏng giữa hành trình hoặc tự chuyển người đã có vé sang xe khác.

Nếu không hỏng, chuyến có thể bị trễ khởi hành theo tỷ lệ cấu hình. Số phút trễ là số nguyên ngẫu nhiên từ 1 đến mức tối đa. Giờ khởi hành, đến nơi, đón từng điểm và sẵn sàng lượt sau đều lùi tương ứng. Khoảng trễ là chờ trước khởi hành, không cộng vào phút lái. Mốc mở đặt chỗ vẫn dựa trên giờ kế hoạch, không bị lùi theo giờ khởi hành thực tế. Chuyến đã xác nhận và chỗ đã phân không bị lấy lại.

Sự cố được lấy mẫu tại bước chuẩn bị xác nhận lịch, chưa phải phát sinh bất ngờ giữa hành trình. Bộ giải chưa tối ưu xác suất hỏng hoặc trễ trực tiếp trong hàm mục tiêu; chu kỳ sau phản ứng với thời điểm xe sẵn sàng đã cập nhật. Kiểm tra hỏng có thể nằm tại thời điểm xe sẵn sàng sau chuyến trước trong khoảng xác nhận.

Phép thử dùng hash ổn định theo seed, xe, slot, giờ kế hoạch và loại sự cố. Cùng một tình huống xe/chuyến có cùng kết quả giữa các phương pháp, không tiêu thụ bộ sinh ngẫu nhiên của nhu cầu. Số chuyến khác nhau dẫn tới số lần thử khác nhau. Tỷ lệ nhập là xác suất, không ép đúng tỷ lệ trên một mẫu ít chuyến; 0% tắt sự cố, 100% xảy ra ở mọi lần thử phù hợp. Hỏng được kiểm tra trước trễ; một lần hỏng không đồng thời tính là chuyến đã chạy bị trễ.

Kết quả JSON và thí nghiệm CSV có số chuyến trễ, tỷ lệ trễ thực tế, phút trễ trung bình, số lần hỏng, số lần thử khởi hành, tỷ lệ hỏng thực tế và tổng phút sửa. Tỷ lệ trễ lấy mẫu trên chuyến đã xác nhận; tỷ lệ hỏng lấy mẫu trên chuyến đã xác nhận cộng lần hỏng trước chuyến. Khi mẫu số bằng 0, tỷ lệ là null. Trang So sánh hiển thị số chuyến trễ và lần hỏng; bảng Sự cố ghi thời điểm, xe, loại và thời gian kết thúc.

### Bốn phương pháp đối chứng

1. Lịch cố định: mỗi xe chạy từ vị trí ban đầu và luân phiên hai chiều theo slot, không xem nhu cầu sinh ngẫu nhiên.
2. Tối ưu một lần: CP-SAT tính ở đầu ngày từ profile dự báo và yêu cầu đã xuất hiện. Nếu không tìm được lịch, dùng lịch cố định và ghi fallback.
3. Phản ứng greedy: chọn xe khả thi gần nhất theo nhu cầu đã quan sát trong khoảng xác nhận.
4. Rolling Horizon: tối ưu lại theo chu kỳ, sử dụng vị trí nguồn lực, nhu cầu quan sát, dự báo và tính ổn định đề xuất.

Mọi phương pháp dùng cùng dữ liệu, quy tắc mở đặt chỗ, FIFO/điểm, giới hạn giờ lái và sức chứa. Chi phí là đơn vị giả lập. Thời gian chờ là chờ thêm so với slot tại điểm đón. Hiệu suất ghế = số ghế-chặng đã dùng / số ghế-chặng vận hành. Jain tính trên tỷ lệ phục vụ hai chiều; khi không phục vụ ai thì không xác định. Số thay đổi đề xuất không phải số lần đổi vé đã xác nhận.

## Kiểm tra và chạy nhiều lần

```powershell
.\.venv\Scripts\python.exe -X utf8 -m unittest discover -s tests -v
.\.venv\Scripts\python.exe -X utf8 run_experiment.py --seeds 30 --scenario return_peak --output results\return_peak
```

CLI xuất JSON và CSV. Kiểm tra sau mỗi lần chạy: không dịch chuyển xe tức thời, không điều chuyển trong quá khứ, không vượt giờ lái, không đặt trùng người/ghế-chặng và không phân ghế trước mốc mở.

Dùng `--config duong-dan\ket-qua.json` để chạy nhiều seed với đúng các trọng số và nguồn lực đã xuất từ giao diện. Bản mô phỏng mở sẵn bằng tiến trình nền có thể dừng bằng `powershell -ExecutionPolicy Bypass -File .\stop.ps1`.

## Cấu trúc

```text
SeatChain_Simulation/
  simulation/
    config.py       # Tham số và kiểm tra dữ liệu
    scenarios.py    # Bộ sinh nhu cầu có seed
    priority.py     # Điểm, điều kiện mở và phân ghế
    optimizer.py    # Đường đi nguồn lực và mô hình CP-SAT
    engine.py       # Đồng hồ, xác nhận lịch, kiểm chứng, chỉ số
  web/              # Giao diện, bản đồ sơ đồ, bảng kết quả
  tests/            # Các tình huống nghiệp vụ và bộ giải
  server.py         # Web local và tác vụ chạy nền
  run_experiment.py # Thí nghiệm nhiều seed
  start.ps1 / start.bat
  requirements.txt / requirements.lock.txt
```

Mở rộng nghiên cứu tiếp theo: ghép tài xế độc lập, ca nghỉ đầy đủ, sự cố giữa hành trình, tối ưu đồng thời FIFO và phân ghế, nhiều ngày/học kỳ, GPS/giao thông thật, giao diện duyệt phương án và kiểm soát phiên bản như backend vận hành. Những phần này không được giả lập là đã có.

Nguồn kỹ thuật: [OR-Tools CP-SAT](https://developers.google.com/optimization/cp/cp_solver), [Rolling horizon cho vận chuyển thích ứng](https://arxiv.org/abs/2503.07812). Đây là mô hình triển khai thử nghiệm theo phương án đã thảo luận, chưa phải kết quả nghiên cứu đã được xác nhận.
