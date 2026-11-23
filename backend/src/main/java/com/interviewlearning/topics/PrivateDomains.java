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

    private static final Set<String> ALL = Set.of(ME);

    private PrivateDomains() {
    }

    public static boolean isPrivate(String domainId) {
        return domainId != null && ALL.contains(domainId);
    }
}
