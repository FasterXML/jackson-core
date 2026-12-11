package tools.jackson.core.unittest.constraints;

import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.exc.StreamConstraintsException;

/**
 * {@link StreamReadConstraints} that records number lengths for which validation
 * failed, to verify that limits are checked early enough (not after buffering
 * the whole value).
 */
final class RecordingStreamReadConstraints extends StreamReadConstraints
{
    private static final long serialVersionUID = 1L;

    int failingIntegerLength;
    int failingFPLength;

    RecordingStreamReadConstraints(int maxNumLen) {
        super(DEFAULT_MAX_DEPTH, DEFAULT_MAX_DOC_LEN, DEFAULT_MAX_TOKEN_COUNT,
                maxNumLen, DEFAULT_MAX_STRING_LEN, DEFAULT_MAX_NAME_LEN);
    }

    /**
     * @return Length of integer or floating-point value that failed validation
     */
    int failingLength() {
        return Math.max(failingIntegerLength, failingFPLength);
    }

    @Override
    public void validateIntegerLength(int length) throws StreamConstraintsException {
        try {
            super.validateIntegerLength(length);
        } catch (StreamConstraintsException e) {
            failingIntegerLength = length;
            throw e;
        }
    }

    @Override
    public void validateFPLength(int length) throws StreamConstraintsException {
        try {
            super.validateFPLength(length);
        } catch (StreamConstraintsException e) {
            failingFPLength = length;
            throw e;
        }
    }
}
