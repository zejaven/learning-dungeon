import org.springframework.jdbc.core.JdbcTemplate;
import taskkit.TaskApp;
import visual.TestKit;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Hidden tests: Spring Data JPA and real concurrent transactions over H2 (READ COMMITTED by default). */
public class Main {
    private static JdbcTemplate jdbc;
    private static RosterService roster;
    private static Interference interference;

    public static void main(String[] args) {
        TaskApp app = TaskApp.start("roster",
                "create table doctors (id bigint primary key, login varchar(20), shift varchar(10), "
                        + "on_duty boolean, overtime_hours int)",
                Doctor.class, DoctorRepository.class, Interference.class, RosterService.class);
        jdbc = app.jdbc();
        roster = app.bean(RosterService.class);
        interference = app.bean(Interference.class);

        TestKit.run(5000,
                TestKit.test("a doctor of a three-doctor shift goes off duty: on duty left, outcome",
                        List.of(2, "ok"), () -> {
                            reset();
                            String outcome = attempt(() -> roster.goOffDuty(3));
                            return List.of(onDuty("day"), outcome);
                        }),
                TestKit.test("the last doctor on duty of a shift cannot go off duty",
                        List.of(1, "refused"), () -> {
                            reset();
                            jdbc.update("update doctors set on_duty = false where id = 2");
                            String outcome = attempt(() -> roster.goOffDuty(1));
                            return List.of(onDuty("night"), outcome);
                        }),
                TestKit.test("both doctors of the night shift ask to go off duty at the same moment: one of them stays",
                        List.of(1, List.of("ok", "refused")), () -> {
                            reset();
                            List<String> outcomes = together(() -> roster.goOffDuty(1), () -> roster.goOffDuty(2));
                            return List.of(onDuty("night"), outcomes);
                        }),
                TestKit.test("two overtime entries of 2 h and 3 h for one doctor at the same moment: both count",
                        List.of(5, List.of("ok", "ok")), () -> {
                            reset();
                            List<String> outcomes = together(() -> roster.addOvertime(3, 2), () -> roster.addOvertime(3, 3));
                            return List.of(overtime(3), outcomes);
                        }),
                TestKit.test("a doctor with 4 h logs 3 h twice at the same moment: one entry is refused, 7 h stay",
                        List.of(7, List.of("ok", "refused")), () -> {
                            reset();
                            List<String> outcomes = together(() -> roster.addOvertime(1, 3), () -> roster.addOvertime(1, 3));
                            return List.of(overtime(1), outcomes);
                        }),
                TestKit.test("a single entry over the 8 h cap is refused and nothing is logged",
                        List.of(4, "refused"), () -> {
                            reset();
                            String outcome = attempt(() -> roster.addOvertime(1, 5));
                            return List.of(overtime(1), outcome);
                        }),
                TestKit.test("the night report while Brown logs 2 h and goes off duty: names and overtime from one moment",
                        List.of(List.of("Dr. Adams", "Dr. Brown"), 4), () -> {
                            reset();
                            interference.duringNextCall(() -> {
                                roster.addOvertime(2, 2);
                                roster.goOffDuty(2);
                            });
                            ShiftReport report = roster.report("night");
                            interference.finish();
                            return List.of(report.onDuty(), report.overtimeHours());
                        })
        );
    }

    private static void reset() {
        jdbc.update("delete from doctors");
        jdbc.update("insert into doctors values "
                + "(1, 'adams', 'night', true, 4), (2, 'brown', 'night', true, 0), "
                + "(3, 'clark', 'day', true, 0), (4, 'davis', 'day', true, 0), (5, 'evans', 'day', true, 0)");
    }

    /** Runs {@code first}; while it pages, {@code second} arrives as another request. Outcomes sorted. */
    private static List<String> together(Runnable first, Runnable second) throws InterruptedException {
        List<String> outcomes = Collections.synchronizedList(new ArrayList<>());
        interference.duringNextCall(() -> outcomes.add(attempt(second)));
        outcomes.add(attempt(first));
        interference.finish();
        List<String> sorted = new ArrayList<>(outcomes);
        Collections.sort(sorted);
        return sorted;
    }

    private static String attempt(Runnable request) {
        try {
            request.run();
            return "ok";
        } catch (RosterRefusedException e) {
            return "refused";
        } catch (RuntimeException e) {
            return "failed: " + e.getClass().getSimpleName();
        }
    }

    private static int onDuty(String shift) {
        return jdbc.queryForObject("select count(*) from doctors where shift = ? and on_duty", Integer.class, shift);
    }

    private static int overtime(long id) {
        return jdbc.queryForObject("select overtime_hours from doctors where id = ?", Integer.class, id);
    }
}
