package com.interviewlearning.ai;

/** AI work categories mapped to provider-specific model and permission choices. */
public enum AiTask {
    ASSISTANT(false, false),
    EVALUATE(false, false),
    /**
     * A read-only judgement that needs the strong model: tying a company's problems to the
     * candidate's experience and discussing it ({@code me.FitService}). What it settles is
     * repeated to an interviewer, so it is not given to the cheap model.
     */
    DISCUSS(false, true),
    CLASSIFY(true, false),
    GENERATE_TOPIC(true, true),
    REGENERATE_VERSION(true, true),
    GENERATE_ATOMS(true, true),
    GENERATE_TASKS(true, true),
    /** A topic's cheat sheet: a summary of a finished explanation, so the cheaper model. */
    GENERATE_CHEATSHEET(true, false);

    private final boolean writesFiles;
    private final boolean needsStrongModel;

    AiTask(boolean writesFiles, boolean needsStrongModel) {
        this.writesFiles = writesFiles;
        this.needsStrongModel = needsStrongModel;
    }

    public boolean writesFiles() {
        return writesFiles;
    }

    public boolean needsStrongModel() {
        return needsStrongModel;
    }
}
