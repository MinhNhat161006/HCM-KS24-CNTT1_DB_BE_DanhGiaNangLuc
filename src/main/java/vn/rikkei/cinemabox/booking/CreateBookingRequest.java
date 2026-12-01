package vn.rikkei.cinemabox.booking;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record CreateBookingRequest(
        @NotNull(message = "customerId là bắt buộc")
        Long customerId,

        @NotNull(message = "showtimeId là bắt buộc")
        Long showtimeId,

        @NotNull(message = "quantity là bắt buộc")
        @Min(value = 1, message = "quantity phải từ 1 đến 5")
        @Max(value = 5, message = "quantity phải từ 1 đến 5")
        Integer quantity) {
}
