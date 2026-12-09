package edu.yu.parallel.cookbook;

/** Base class of the page service's errors (given code). */
public class ServiceException extends Exception {
    public ServiceException(String message) {
        super(message);
    }

    /** The image matches no page of the cookbook, or is not a readable image. */
    public static class UnknownPage extends ServiceException {
        public UnknownPage(String message) {
            super(message);
        }
    }

    /**
     * The call was over the service's rate limit and was not run (like HTTP 429). Calling again
     * after {@link #retryAfterMillis} succeeds unless other calls take the capacity first.
     */
    public static class RateLimited extends ServiceException {
        private final long retryAfterMillis;

        public RateLimited(String message, long retryAfterMillis) {
            super(message);
            this.retryAfterMillis = retryAfterMillis;
        }

        /** How long until the service accepts another call, in milliseconds (at least 1). */
        public long retryAfterMillis() {
            return retryAfterMillis;
        }
    }

    /** The call failed this time; the same page succeeds on a later attempt. */
    public static class Transient extends ServiceException {
        public Transient(String message) {
            super(message);
        }
    }
}
