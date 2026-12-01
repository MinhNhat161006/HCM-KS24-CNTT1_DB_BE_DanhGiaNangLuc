package vn.rikkei.cinemabox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import vn.rikkei.cinemabox.booking.Booking;
import vn.rikkei.cinemabox.booking.BookingRepository;
import vn.rikkei.cinemabox.booking.BookingService;
import vn.rikkei.cinemabox.booking.CreateBookingRequest;
import vn.rikkei.cinemabox.common.NotEnoughSeatsException;
import vn.rikkei.cinemabox.customer.Customer;
import vn.rikkei.cinemabox.customer.CustomerRepository;
import vn.rikkei.cinemabox.movie.Movie;
import vn.rikkei.cinemabox.movie.MovieRepository;
import vn.rikkei.cinemabox.payment.PaymentFailedException;
import vn.rikkei.cinemabox.showtime.Room;
import vn.rikkei.cinemabox.showtime.RoomRepository;
import vn.rikkei.cinemabox.showtime.Showtime;
import vn.rikkei.cinemabox.showtime.ShowtimeRepository;

@SpringBootTest
@AutoConfigureMockMvc
class BookingServiceTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private BookingService bookingService;

    @Autowired
    private BookingRepository bookingRepository;

    @Autowired
    private CustomerRepository customerRepository;

    @Autowired
    private MovieRepository movieRepository;

    @Autowired
    private RoomRepository roomRepository;

    @Autowired
    private ShowtimeRepository showtimeRepository;

    private final List<Long> createdCustomerIds = new ArrayList<>();
    private final List<Long> createdShowtimeIds = new ArrayList<>();

    @AfterEach
    void cleanUpTestData() {
        for (Long showtimeId : createdShowtimeIds) {
            bookingRepository.deleteAll(bookingRepository.findByShowtime_Id(showtimeId));
            showtimeRepository.deleteById(showtimeId);
        }
        for (Long customerId : createdCustomerIds) {
            customerRepository.deleteById(customerId);
        }
    }

    @Test
    void goldCustomerGetsIntegerDiscountAndBookingReservesSeats() throws Exception {
        Customer customer = createCustomer("GOLD");
        Showtime showtime = createShowtime(8, 100_001L);

        MvcResult result = mvc.perform(post("/api/bookings")
                .contentType(MediaType.APPLICATION_JSON)
                .content(requestJson(customer.getId(), showtime.getId(), 1)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalAmount").value(95_000))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.paymentRef").isNotEmpty())
                .andReturn();

        JsonNode response = objectMapper.readTree(result.getResponse().getContentAsString());
        assertEquals(8, response.size());
        assertEquals(7, reloadShowtime(showtime.getId()).getAvailableSeats());
    }

    @Test
    void rejectedPaymentReturns402AndRollsBackSeatChangeAndBooking() throws Exception {
        Customer customer = createCustomer("STANDARD");
        Showtime showtime = createShowtime(5, 300_000L);

        mvc.perform(post("/api/bookings")
                .contentType(MediaType.APPLICATION_JSON)
                .content(requestJson(customer.getId(), showtime.getId(), 4)))
                .andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.error").value("PAYMENT_FAILED"));

        assertEquals(5, reloadShowtime(showtime.getId()).getAvailableSeats());
        assertEquals(0, bookingRepository.countByShowtime_IdAndStatus(showtime.getId(), "CONFIRMED"));
    }

    @Test
    void validationMissingResourcesAndInsufficientSeatsReturnSpecifiedErrors() throws Exception {
        Customer customer = createCustomer("STANDARD");
        Showtime showtime = createShowtime(1, 100_000L);

        mvc.perform(post("/api/bookings")
                .contentType(MediaType.APPLICATION_JSON)
                .content(requestJson(customer.getId(), showtime.getId(), 0)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"));

        mvc.perform(post("/api/bookings")
                .contentType(MediaType.APPLICATION_JSON)
                .content(requestJson(customer.getId(), showtime.getId(), 6)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"));

        mvc.perform(post("/api/bookings")
                .contentType(MediaType.APPLICATION_JSON)
                .content(requestJson(Long.MAX_VALUE, showtime.getId(), 1)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));

        mvc.perform(post("/api/bookings")
                .contentType(MediaType.APPLICATION_JSON)
                .content(requestJson(customer.getId(), Long.MAX_VALUE, 1)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));

        mvc.perform(post("/api/bookings")
                .contentType(MediaType.APPLICATION_JSON)
                .content(requestJson(customer.getId(), showtime.getId(), 2)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("NOT_ENOUGH_SEATS"));

        assertEquals(1, reloadShowtime(showtime.getId()).getAvailableSeats());
        assertEquals(0, bookingRepository.countByShowtime_IdAndStatus(showtime.getId(), "CONFIRMED"));
    }

    @Test
    void tenConcurrentRequestsSellExactlyFiveSeats() throws Exception {
        Customer customer = createCustomer("STANDARD");
        Showtime showtime = createShowtime(5, 100_000L);
        int requestCount = 10;

        ExecutorService executor = Executors.newFixedThreadPool(requestCount);
        CountDownLatch ready = new CountDownLatch(requestCount);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();

        try {
            for (int i = 0; i < requestCount; i++) {
                results.add(executor.submit(() -> {
                    ready.countDown();
                    await(start);
                    try {
                        bookingService.create(new CreateBookingRequest(customer.getId(), showtime.getId(), 1));
                        return true;
                    } catch (NotEnoughSeatsException ex) {
                        return false;
                    }
                }));
            }

            assertTrue(ready.await(5, TimeUnit.SECONDS), "Tất cả luồng phải sẵn sàng");
            start.countDown();

            int successful = 0;
            int rejected = 0;
            for (Future<Boolean> result : results) {
                if (result.get(15, TimeUnit.SECONDS)) {
                    successful++;
                } else {
                    rejected++;
                }
            }

            assertEquals(5, successful);
            assertEquals(5, rejected);
            assertEquals(0, reloadShowtime(showtime.getId()).getAvailableSeats());
            assertEquals(5, bookedQuantity(showtime.getId()));
        } finally {
            start.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void concurrentPaymentFailuresRollbackBeforeValidRequestsUseSeats() throws Exception {
        Customer customer = createCustomer("STANDARD");
        Showtime showtime = createShowtime(4, 300_000L);
        int requestsPerGroup = 4;
        int requestCount = requestsPerGroup * 2;

        ExecutorService executor = Executors.newFixedThreadPool(requestCount);
        CountDownLatch ready = new CountDownLatch(requestCount);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch paymentFailuresFinished = new CountDownLatch(requestsPerGroup);
        List<Future<String>> results = new ArrayList<>();

        try {
            for (int i = 0; i < requestsPerGroup; i++) {
                results.add(executor.submit(() -> {
                    ready.countDown();
                    await(start);
                    try {
                        bookingService.create(new CreateBookingRequest(customer.getId(), showtime.getId(), 4));
                        return "UNEXPECTED_SUCCESS";
                    } catch (PaymentFailedException ex) {
                        return "PAYMENT_FAILED";
                    } catch (NotEnoughSeatsException ex) {
                        return "NOT_ENOUGH_SEATS";
                    } finally {
                        paymentFailuresFinished.countDown();
                    }
                }));
            }

            for (int i = 0; i < requestsPerGroup; i++) {
                results.add(executor.submit(() -> {
                    ready.countDown();
                    await(start);
                    if (!paymentFailuresFinished.await(15, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Các giao dịch lỗi chưa hoàn tất");
                    }
                    bookingService.create(new CreateBookingRequest(customer.getId(), showtime.getId(), 1));
                    return "CONFIRMED";
                }));
            }

            assertTrue(ready.await(5, TimeUnit.SECONDS), "Tất cả luồng phải sẵn sàng");
            start.countDown();

            List<String> outcomes = new ArrayList<>();
            for (Future<String> result : results) {
                outcomes.add(result.get(20, TimeUnit.SECONDS));
            }

            assertEquals(requestsPerGroup, outcomes.stream().filter("PAYMENT_FAILED"::equals).count());
            assertEquals(requestsPerGroup, outcomes.stream().filter("CONFIRMED"::equals).count());
            assertEquals(0, reloadShowtime(showtime.getId()).getAvailableSeats());
            assertEquals(4, bookedQuantity(showtime.getId()));
        } finally {
            start.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void cancellationRestoresSeatsAndRejectsRepeatedOrUnknownCancellation() throws Exception {
        Customer customer = createCustomer("STANDARD");
        Showtime showtime = createShowtime(6, 100_000L);
        MvcResult bookingResult = mvc.perform(post("/api/bookings")
                .contentType(MediaType.APPLICATION_JSON)
                .content(requestJson(customer.getId(), showtime.getId(), 2)))
                .andExpect(status().isCreated())
                .andReturn();
        long bookingId = objectMapper.readTree(bookingResult.getResponse().getContentAsString())
                .get("id").asLong();

        mvc.perform(post("/api/bookings/{id}/cancel", bookingId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        assertEquals(6, reloadShowtime(showtime.getId()).getAvailableSeats());

        mvc.perform(post("/api/bookings/{id}/cancel", bookingId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("INVALID_STATE"));

        mvc.perform(post("/api/bookings/{id}/cancel", Long.MAX_VALUE))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));
    }

    private Customer createCustomer(String memberLevel) {
        Customer customer = new Customer();
        customer.setFullName("Khách kiểm thử");
        customer.setEmail("booking-" + UUID.randomUUID() + "@example.com");
        customer.setMemberLevel(memberLevel);
        Customer saved = customerRepository.save(customer);
        createdCustomerIds.add(saved.getId());
        return saved;
    }

    private Showtime createShowtime(int availableSeats, long price) {
        Movie movie = movieRepository.findById(1L).orElseThrow();
        Room room = roomRepository.findById(1L).orElseThrow();
        Showtime showtime = new Showtime();
        showtime.setMovie(movie);
        showtime.setRoom(room);
        showtime.setStartTime(LocalDateTime.now().plusDays(1));
        showtime.setPrice(price);
        showtime.setAvailableSeats(availableSeats);
        Showtime saved = showtimeRepository.save(showtime);
        createdShowtimeIds.add(saved.getId());
        return saved;
    }

    private Showtime reloadShowtime(Long showtimeId) {
        return showtimeRepository.findById(showtimeId).orElseThrow();
    }

    private int bookedQuantity(Long showtimeId) {
        return bookingRepository.findByShowtime_IdAndStatus(showtimeId, "CONFIRMED").stream()
                .mapToInt(Booking::getQuantity)
                .sum();
    }

    private String requestJson(Long customerId, Long showtimeId, int quantity) {
        return """
                {"customerId": %d, "showtimeId": %d, "quantity": %d}
                """.formatted(customerId, showtimeId, quantity);
    }

    private void await(CountDownLatch latch) throws InterruptedException {
        if (!latch.await(10, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Hết thời gian chờ đồng bộ luồng");
        }
    }
}
