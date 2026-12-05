/**
 * The pager and the staff directory the tests plug in. On the call they are armed
 * for, another request runs on its own thread, as if it had arrived at that moment.
 * The caller waits for it at most 700 ms: if that request is blocked by a lock the
 * caller holds, the caller goes on and the other request finishes after it.
 */
public class Interference implements Pager, StaffDirectory {
    private volatile Runnable pending;
    private Thread running;

    void duringNextCall(Runnable otherRequest) {
        pending = otherRequest;
        running = null;
    }

    /** Waits until the other request has finished. */
    void finish() throws InterruptedException {
        pending = null;
        if (running != null) {
            running.join(5000);
        }
    }

    @Override
    public void page(String shift, String message) {
        interfere();
    }

    @Override
    public String displayName(String login) {
        interfere();
        return "Dr. " + Character.toUpperCase(login.charAt(0)) + login.substring(1);
    }

    private void interfere() {
        Runnable otherRequest = pending;
        if (otherRequest == null) {
            return;
        }
        pending = null;
        Thread thread = new Thread(otherRequest);
        running = thread;
        thread.start();
        try {
            thread.join(700);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
