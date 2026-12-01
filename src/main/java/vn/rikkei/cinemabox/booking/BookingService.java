package vn.rikkei.cinemabox.booking;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import org.springframework.stereotype.Service;

@Service
public class BookingService {

    private final BookingTxService bookingTxService;
    private final ConcurrentHashMap<Long, ReentrantLock> showtimeLocks = new ConcurrentHashMap<>();

    public BookingService(BookingTxService bookingTxService) {
        this.bookingTxService = bookingTxService;
    }

    public BookingResponse create(CreateBookingRequest request) {
        ReentrantLock lock = lockFor(request.showtimeId());
        lock.lock();
        try {
            return bookingTxService.create(request);
        } finally {
            lock.unlock();
        }
    }

    public BookingResponse cancel(Long bookingId) {
        Long showtimeId = bookingTxService.findShowtimeIdForBooking(bookingId);
        ReentrantLock lock = lockFor(showtimeId);
        lock.lock();
        try {
            return bookingTxService.cancel(bookingId);
        } finally {
            lock.unlock();
        }
    }

    private ReentrantLock lockFor(Long showtimeId) {
        return showtimeLocks.computeIfAbsent(showtimeId, ignored -> new ReentrantLock());
    }
}
