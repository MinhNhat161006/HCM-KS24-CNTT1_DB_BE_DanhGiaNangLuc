# Bài làm CinemaBox – Database + Backend

Họ tên: Nguyễn Hoàng Minh Nhật
Mã sinh viên:
Lớp: HCM-KS24-CNTT1

## Pha 1 (không dùng AI)

Tự đánh dấu phần đã xong trước mốc 1 (chỉ để GV tham khảo, không thay cho kết quả chấm):

- [x] I1  - [x] I2  - [x] I3  - [x] Endpoint GET /api/movies/{id}/showtimes
- [x] F1  - [x] F2  - [x] F3  - [x] API khách hàng (tạo, xem, danh sách, validate, lỗi)

Ghi chú (nếu có):

## Pha 2 (được dùng AI)

- [x] 4.1 Tầng Intern (I1–I3 và API danh sách suất chiếu)
- [x] 4.2 Tầng Fresher (F1–F3 và API khách hàng)
- [x] 4.3.1 API đặt vé
- [x] 4.3.2 Đặt vé đồng thời, không bán vượt số ghế
- [x] 4.3.3 Test tình huống khó
- [x] 4.3.4 API huỷ vé, ràng buộc CSDL và kiểm thử đồng thời

### Cách bạn chống bán vượt số ghế khi nhiều người đặt cùng lúc

`BookingService` dùng `ConcurrentHashMap<Long, ReentrantLock>` để khóa riêng theo `showtimeId` trước khi mở transaction; vì vậy các request cùng suất được xử lý lần lượt, còn các suất khác nhau vẫn chạy song song. Sau đó `BookingTxService` khóa dòng suất chiếu bằng `PESSIMISTIC_WRITE` để đọc số ghế mới nhất trong CSDL, và `schema.sql` có thêm `CHECK (available_seats >= 0)` làm lớp bảo vệ cuối cùng. Cách tách khóa ngoài transaction giúp tránh stale read và không để các luồng cùng suất chờ khóa H2 trong lúc cổng thanh toán mất khoảng 80 ms. Tôi kiểm chứng bằng test 10 luồng tranh 5 ghế và test đồng thời có thanh toán bị từ chối trong `BookingServiceTest`.

### Cách bạn hoàn tác khi thanh toán lỗi

Việc đặt vé chạy trong `BookingTxService` với `@Transactional(rollbackFor = Exception.class)`; số ghế được giảm trong transaction trước khi gọi `paymentGateway.charge(...)`. Nếu cổng thanh toán ném `PaymentFailedException`, Spring rollback thay đổi số ghế và không lưu vé; `GlobalExceptionHandler` trả HTTP 402 với mã lỗi `PAYMENT_FAILED`. Test giao dịch trên 1.000.000 đồng xác nhận số ghế được giữ nguyên và không có vé `CONFIRMED`.

### Test bạn đã viết (tên lớp, tên test, mỗi test kiểm tra điều gì)

- `BookingServiceTest#goldCustomerGetsIntegerDiscountAndBookingReservesSeats`: khách `GOLD` mua vé giá 100.001 đồng, xác nhận giảm giá số nguyên còn 95.000 đồng, ghế giảm đúng một, phản hồi 201 có `paymentRef`.
- `BookingServiceTest#rejectedPaymentReturns402AndRollsBackSeatChangeAndBooking`: thanh toán vượt hạn mức trả 402 `PAYMENT_FAILED`; số ghế rollback và không có booking `CONFIRMED`.
- `BookingServiceTest#validationMissingResourcesAndInsufficientSeatsReturnSpecifiedErrors`: quantity 0/6 trả 400 `VALIDATION_FAILED`, khách hoặc suất không tồn tại trả 404, thiếu ghế trả 409 `NOT_ENOUGH_SEATS`.
- `BookingServiceTest#tenConcurrentRequestsSellExactlyFiveSeats`: 10 luồng cùng đặt một suất có 5 ghế; đúng 5 request thành công, 5 request bị từ chối vì hết ghế, số ghế còn 0.
- `BookingServiceTest#concurrentPaymentFailuresRollbackBeforeValidRequestsUseSeats`: 8 worker được khởi chạy cùng đợt; 4 request mua 4 vé được đồng bộ xử lý trước để đều chạm cổng thanh toán và bị từ chối, sau đó 4 request mua 1 vé hoàn tất. Test xác nhận rollback không làm mất ghế và tổng ghế được bảo toàn.
- `BookingServiceTest#cancellationRestoresSeatsAndRejectsRepeatedOrUnknownCancellation`: huỷ vé `CONFIRMED` trả 200, đổi trạng thái thành `CANCELLED` và trả ghế; huỷ lần hai trả 409 `INVALID_STATE`, mã vé không tồn tại trả 404.

### Nhật ký dùng AI

| # | Bạn hỏi AI điều gì | AI gợi ý gì | Bạn giữ / sửa / bỏ, vì sao |
|---|---|---|---|
| 1 | Cách dùng `@Lock(LockModeType.PESSIMISTIC_WRITE)` trong Spring Data JPA và tách `BookingService` / `BookingTxService` để rollback khi thanh toán lỗi. | Khóa dòng suất chiếu trong repository; giữ transaction ở service riêng và gọi cổng thanh toán bên trong transaction. | **Giữ.** Cách này bảo đảm cập nhật ghế và lưu vé cùng transaction. Tôi kiểm chứng bằng test thanh toán trên 1.000.000 đồng trong `BookingServiceTest`; test chạy xanh, số ghế không bị trừ và không có vé `CONFIRMED`. |
| 2 | Cách chống race condition khi nhiều luồng đặt cùng suất chiếu. | Phương án ban đầu là dùng `synchronized` trực tiếp trên phương thức `@Transactional`. | **Sửa.** Nếu khóa nằm trong phạm vi transaction, luồng sau có thể chờ trong khi transaction trước chưa commit; khóa toàn phương thức còn làm các suất khác nhau phải chờ nhau. Tôi chuyển sang `ReentrantLock` theo từng `showtimeId` trong `BookingService` không có `@Transactional`, rồi gọi `BookingTxService`; test 10 luồng tranh 5 ghế và test hỗn hợp 8 worker đều chạy xanh. |
| 3 | Cách tính giảm 5% cho khách `GOLD` và làm tròn xuống đến đồng. | Gợi ý `(long) Math.floor(price * quantity * 0.95)`. | **Loại bỏ.** Phép tính `double` có thể gặp sai số dấu phẩy động. Tôi dùng phép tính số nguyên `(subtotal * 95L) / 100L`; test khách `GOLD` mua vé 100.001 đồng xác nhận kết quả chính xác là 95.000 đồng. |
