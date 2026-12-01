package vn.rikkei.cinemabox.customer;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.LocalDateTime;

public record CustomerResponse(
        Long id,
        String fullName,
        String email,
        String phone,
        String memberLevel,
        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ss")
        LocalDateTime createdAt) {

    public static CustomerResponse from(Customer customer) {
        return new CustomerResponse(customer.getId(), customer.getFullName(), customer.getEmail(),
                customer.getPhone(), customer.getMemberLevel(), customer.getCreatedAt());
    }
}
