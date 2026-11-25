package com.interviewlearning.topics;

import java.util.Set;

/**
 * Domains whose topics are built from the user's own data and therefore live in
 * the private topic root ({@code RepoPaths.privateTopicsDir()}), outside Git.
 *
 * <p>Privacy itself is decided by the ROOT a path sits in, not by a topic's
 * domain: {@code GitAutoCommit} skips every path under the private root. This
 * class only says which domains must be created there, and lets
 * {@code TopicContractTest} reject one that ended up in the public root.
 */
public final class PrivateDomains {

    /** "About myself": interview questions answered from the candidate's own profile. */
    public static final String ME = "me";

    /** What to know about an employer before an interview there; which employers is the user's own business. */
    public static final String COMPANY = "company";

    private static final Set<String> ALL = Set.of(ME, COMPANY);

    private PrivateDomains() {
    }

    /** Every private domain id, sorted — what another app asks before ordering a private topic. */
    public static java.util.List<String> all() {
        return ALL.stream().sorted().toList();
    }

    public static boolean isPrivate(String domainId) {
        return domainId != null && ALL.contains(domainId);
    }

    /**
     * Whether a folder of the private root can be the output of a {@code domainId}
     * generation. All private domains share that root, and two of their runs may
     * overlap: a run that counted the other's topic (or the {@code .rebuild} folder
     * holding a topic set aside) as its own would discard it as "one topic too many".
     * So a run owns no dot-folder and no folder named for another private domain;
     * a misnamed folder of its own still counts, and is rejected by its checks.
     */
    public static boolean mayBelongTo(String domainId, String folder) {
        if (folder.startsWith(".")) {
            return false;
        }
        return ALL.stream().filter(d -> !d.equals(domainId)).noneMatch(d -> folder.startsWith(d + "-"));
    }
}
