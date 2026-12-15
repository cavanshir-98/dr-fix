package tech.masterfix.model;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/** Audit trail: who took / declined / completed which job and when. */
@Entity
@Table(name = "job_events", indexes = {
        @Index(name = "idx_job_events_booking", columnList = "booking_id"),
        @Index(name = "idx_job_events_technician", columnList = "technician_id")
})
public class JobEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "booking_id")
    private Booking booking;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "technician_id")
    private Technician technician;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40)
    private JobEventType type;

    @Column(length = 500)
    private String note;

    /** "admin", technician email, or "system". */
    private String actor;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    public JobEvent() {}

    public JobEvent(Booking booking, Technician technician, JobEventType type, String note, String actor) {
        this.booking = booking;
        this.technician = technician;
        this.type = type;
        this.note = note;
        this.actor = actor;
    }

    public Long getId() { return id; }
    public Booking getBooking() { return booking; }
    public Technician getTechnician() { return technician; }
    public JobEventType getType() { return type; }
    public String getNote() { return note; }
    public String getActor() { return actor; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
