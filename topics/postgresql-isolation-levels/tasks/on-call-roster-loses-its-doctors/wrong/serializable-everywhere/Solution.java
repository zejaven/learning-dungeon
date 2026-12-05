import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** A row of the doctors table: who is on which shift, on duty or not, and the overtime logged this week. */
@Entity
@Table(name = "doctors")
@Getter
@Setter
class Doctor {
    @Id
    private Long id;
    private String login;
    private String shift;
    private boolean onDuty;
    private int overtimeHours;
}

interface DoctorRepository extends JpaRepository<Doctor, Long> {
    long countByShiftAndOnDutyTrue(String shift);

    List<Doctor> findByShiftAndOnDutyTrueOrderByLogin(String shift);

    @Query("select coalesce(sum(d.overtimeHours), 0) from Doctor d where d.shift = :shift")
    int overtimeOfShift(String shift);
}

/** The hospital pager. A remote call that takes a while. */
interface Pager {
    void page(String shift, String message);
}

/** The staff directory: a doctor's printable name. A remote call that takes a while. */
interface StaffDirectory {
    String displayName(String login);
}

/** A request the roster rules do not allow. */
class RosterRefusedException extends RuntimeException {
    RosterRefusedException(String reason) {
        super(reason);
    }
}

record ShiftReport(List<String> onDuty, int overtimeHours) {
}

@RequiredArgsConstructor
class RosterService {
    static final int MAX_OVERTIME_HOURS = 8;

    private final DoctorRepository doctors;
    private final Pager pager;
    private final StaffDirectory directory;

    /** A doctor leaves the shift; at least one doctor of every shift must stay on duty. */
    @Transactional(isolation = Isolation.SERIALIZABLE)
    public void goOffDuty(long doctorId) {
        Doctor doctor = doctors.findById(doctorId).orElseThrow();
        if (!doctor.isOnDuty()) {
            return;
        }
        if (doctors.countByShiftAndOnDutyTrue(doctor.getShift()) <= 1) {
            throw new RosterRefusedException(doctor.getLogin() + " is the last doctor on duty");
        }
        pager.page(doctor.getShift(), doctor.getLogin() + " goes off duty");
        doctor.setOnDuty(false);
    }

    /** Logs overtime; a doctor may not exceed MAX_OVERTIME_HOURS in a week. */
    @Transactional(isolation = Isolation.SERIALIZABLE)
    public void addOvertime(long doctorId, int hours) {
        Doctor doctor = doctors.findById(doctorId).orElseThrow();
        if (doctor.getOvertimeHours() + hours > MAX_OVERTIME_HOURS) {
            throw new RosterRefusedException(doctor.getLogin() + " would exceed the overtime cap");
        }
        pager.page(doctor.getShift(), doctor.getLogin() + " logs " + hours + " h of overtime");
        doctor.setOvertimeHours(doctor.getOvertimeHours() + hours);
    }

    /** Who is on duty on the shift, and the overtime the shift has logged, for the head nurse's screen. */
    @Transactional(readOnly = true, isolation = Isolation.SERIALIZABLE)
    public ShiftReport report(String shift) {
        List<String> onDuty = doctors.findByShiftAndOnDutyTrueOrderByLogin(shift).stream()
                .map(doctor -> directory.displayName(doctor.getLogin()))
                .toList();
        int overtime = doctors.overtimeOfShift(shift);
        return new ShiftReport(onDuty, overtime);
    }
}
