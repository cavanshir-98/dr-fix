package tech.masterfix.model;

public enum BookingStatus {
    PENDING,
    /** New job, waiting for a technician (open in the job pool). */
    CONFIRMED,
    /** A technician has been assigned (by admin or by claiming the job). */
    ASSIGNED,
    /** Technician is on site / working on the job. */
    IN_PROGRESS,
    COMPLETED,
    CANCELLED;

    public boolean isOpen() {
        return this == PENDING || this == CONFIRMED;
    }

    public boolean isActive() {
        return this == ASSIGNED || this == IN_PROGRESS;
    }
}
