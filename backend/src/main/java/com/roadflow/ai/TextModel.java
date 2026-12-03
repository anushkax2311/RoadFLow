package com.roadflow.ai;

/** Anything that turns an instruction and some facts into a short piece of text. */
public interface TextModel {

    /** Returns the model's answer, or throws {@link ModelException} with a message the user can read. */
    String generate(String instruction, String facts) throws ModelException;

    /** Like {@link #generate}, but asks for a JSON answer. The default relies on the instruction. */
    default String generateJson(String instruction, String facts) throws ModelException {
        return generate(instruction, facts);
    }

    /** False when no API key is set. Callers then show nothing instead of failing. */
    boolean available();

    class ModelException extends Exception {
        public ModelException(String message) {
            super(message);
        }

        public ModelException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
