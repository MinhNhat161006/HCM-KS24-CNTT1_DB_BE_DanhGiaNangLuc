package vn.rikkei.cinemabox.booking;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BookingRepository extends JpaRepository<Booking, Long> {

    List<Booking> findByShowtime_Id(Long showtimeId);

    List<Booking> findByShowtime_IdAndStatus(Long showtimeId, String status);

    long countByShowtime_IdAndStatus(Long showtimeId, String status);

    @Query("SELECT b.showtime.id FROM Booking b WHERE b.id = :bookingId")
    Optional<Long> findShowtimeIdById(@Param("bookingId") Long bookingId);
}
