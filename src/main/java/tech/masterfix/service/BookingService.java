package tech.masterfix.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tech.masterfix.dto.BookingRequest;
import tech.masterfix.dto.BookingResponse;
import tech.masterfix.model.Booking;
import tech.masterfix.model.BookingStatus;
import tech.masterfix.model.Customer;
import tech.masterfix.model.JobEvent;
import tech.masterfix.model.JobEventType;
import tech.masterfix.repository.BookingRepository;
import tech.masterfix.repository.JobEventRepository;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.stream.Collectors;

@Service
public class BookingService {

    private static final LocalTime OPEN_TIME = LocalTime.of(8, 0);
    private static final LocalTime CLOSE_TIME = LocalTime.of(20, 0);

    private final BookingRepository bookingRepository;
    private final BookingNotificationService bookingNotificationService;
    private final JobEventRepository jobEventRepository;

    public BookingService(BookingRepository bookingRepository,
                          BookingNotificationService bookingNotificationService,
                          JobEventRepository jobEventRepository) {
        this.bookingRepository = bookingRepository;
        this.bookingNotificationService = bookingNotificationService;
        this.jobEventRepository = jobEventRepository;
    }

    @Transactional
    public BookingResponse createBooking(BookingRequest request, Customer customer) {
        if (request.getPreferredDate() == null || request.getPreferredTime() == null) {
            throw new IllegalArgumentException("Preferred date and time are required");
        }
        validateTimeSlot(request.getPreferredTime());

        Booking booking = new Booking();
        if (customer != null) {
            booking.setFullName(customer.getFullName());
            booking.setPhone(blankToDefault(request.getPhone(), customer.getPhone()));
            booking.setEmail(customer.getEmail());
        } else {
            booking.setFullName(blankToDefault(request.getFullName(), "Guest"));
            booking.setPhone(request.getPhone().trim());
            booking.setEmail(blankToDefault(request.getEmail(), "-"));
        }
        booking.setAddress(blankToDefault(request.getAddress(), "-"));
        booking.setCity(blankToDefault(request.getCity(), "-"));
        booking.setState(blankToDefault(request.getState(), "-"));
        booking.setZipCode(blankToDefault(request.getZipCode(), "-"));
        booking.setApplianceType(request.getApplianceType());
        booking.setDescription(blankToDefault(request.getDescription(), "-"));
        booking.setPreferredDate(request.getPreferredDate());
        booking.setPreferredTime(request.getPreferredTime());
        booking.setStatus(BookingStatus.CONFIRMED);
        booking.setCustomer(customer);
        ChannelAttribution.Channel channel = ChannelAttribution.classify(request.getAttribution());
        booking.setSource(channel.source());
        booking.setSourceDetail(channel.detail());

        Booking saved = bookingRepository.save(booking);
        jobEventRepository.save(new JobEvent(saved, null, JobEventType.CREATED,
                saved.getApplianceType() + " · " + saved.getZipCode(), "customer"));
        BookingResponse response = toResponse(saved);
        bookingNotificationService.notifyOwner(response);
        return response;
    }

    public BookingResponse getBooking(Long id, String email) {
        Booking booking = bookingRepository.findByIdAndEmail(id, email)
                .orElseThrow(() -> new IllegalArgumentException("Booking not found"));
        return toResponse(booking);
    }

    public BookingResponse lookupBooking(String confirmationCode, String phone) {
        Long id = parseConfirmationCode(confirmationCode);
        Booking booking = bookingRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Booking not found"));

        if (!phonesMatch(booking.getPhone(), phone)) {
            throw new IllegalArgumentException("Booking not found");
        }

        return toResponse(booking);
    }

    public List<BookingResponse> lookupBookingsByPhone(String phone) {
        String digits = normalizePhoneDigits(phone);
        if (digits.length() < 7) {
            throw new IllegalArgumentException("Enter a valid phone number");
        }

        List<BookingResponse> matches = bookingRepository.findAllByOrderByCreatedAtDesc().stream()
                .filter(booking -> phonesMatch(booking.getPhone(), phone))
                .limit(20)
                .map(this::toResponse)
                .collect(Collectors.toList());

        if (matches.isEmpty()) {
            throw new IllegalArgumentException("No bookings found for this phone number");
        }

        return matches;
    }

    public List<BookingResponse> getAllBookings() {
        return bookingRepository.findAllByOrderByCreatedAtDesc().stream()
                .map(this::toResponse)
                .collect(Collectors.toList());
    }

    public List<BookingResponse> getCustomerBookings(Long customerId) {
        return bookingRepository.findByCustomerIdOrderByCreatedAtDesc(customerId).stream()
                .map(this::toResponse)
                .collect(Collectors.toList());
    }

    public List<String> getAvailableTimeSlots(LocalDate date) {
        List<LocalTime> booked = bookingRepository.findByPreferredDate(date).stream()
                .map(Booking::getPreferredTime)
                .filter(time -> time != null)
                .toList();

        return generateTimeSlots().stream()
                .filter(slot -> !booked.contains(slot))
                .map(LocalTime::toString)
                .collect(Collectors.toList());
    }

    private void validateTimeSlot(LocalTime time) {
        if (time == null) {
            return;
        }
        if (time.isBefore(OPEN_TIME) || time.isAfter(CLOSE_TIME.minusHours(1))) {
            throw new IllegalArgumentException("Time must be between 08:00 and 19:00");
        }
        if (time.getMinute() % 30 != 0) {
            throw new IllegalArgumentException("Time slots are available every 30 minutes");
        }
    }

    private List<LocalTime> generateTimeSlots() {
        List<LocalTime> slots = new java.util.ArrayList<>();
        LocalTime current = OPEN_TIME;
        while (!current.isAfter(CLOSE_TIME.minusHours(1))) {
            slots.add(current);
            current = current.plusMinutes(30);
        }
        return slots;
    }

    BookingResponse toResponse(Booking booking) {
        BookingResponse response = new BookingResponse();
        response.setId(booking.getId());
        response.setFullName(booking.getFullName());
        response.setPhone(booking.getPhone());
        response.setEmail(booking.getEmail());
        response.setAddress(booking.getAddress());
        response.setCity(booking.getCity());
        response.setState(booking.getState());
        response.setZipCode(booking.getZipCode());
        response.setApplianceType(booking.getApplianceType());
        response.setDescription(booking.getDescription());
        response.setPreferredDate(booking.getPreferredDate());
        response.setPreferredTime(booking.getPreferredTime());
        response.setStatus(booking.getStatus());
        response.setCreatedAt(booking.getCreatedAt());
        response.setConfirmationCode(String.format("DF-%06d", booking.getId()));
        return response;
    }

    private static String blankToDefault(String value, String defaultValue) {
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        return value.trim();
    }

    private static Long parseConfirmationCode(String confirmationCode) {
        if (confirmationCode == null || confirmationCode.isBlank()) {
            throw new IllegalArgumentException("Confirmation code is required");
        }

        String normalized = confirmationCode.trim().toUpperCase();
        if (normalized.startsWith("DF-")) {
            normalized = normalized.substring(3);
        }

        try {
            return Long.parseLong(normalized);
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Invalid confirmation code");
        }
    }

    private static boolean phonesMatch(String storedPhone, String providedPhone) {
        String storedDigits = normalizePhoneDigits(storedPhone);
        String providedDigits = normalizePhoneDigits(providedPhone);

        if (storedDigits.isEmpty() || providedDigits.isEmpty()) {
            return false;
        }

        if (storedDigits.equals(providedDigits)) {
            return true;
        }

        // Allow matching when one number includes a leading country code.
        return storedDigits.endsWith(providedDigits) || providedDigits.endsWith(storedDigits);
    }

    private static String normalizePhoneDigits(String phone) {
        if (phone == null) {
            return "";
        }
        return phone.replaceAll("\\D", "");
    }
}
