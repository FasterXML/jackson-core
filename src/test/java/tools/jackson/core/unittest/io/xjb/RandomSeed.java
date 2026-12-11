package tools.jackson.core.unittest.io.xjb;

import java.lang.reflect.Method;
import java.util.Random;

import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.InvocationInterceptor;
import org.junit.jupiter.api.extension.ReflectiveInvocationContext;

/**
 * Per-run random seed for randomized XJB tests, so that inputs differ between
 * runs (exploring more values over time) yet failures stay reproducible:
 * the seed is reported in the failure message, and can be pinned with
 * {@code -Dtest.seed=N}. With {@code -Dtest.seed=0}, tests use their earlier
 * fixed seeds.
 *<p>
 * Register with {@code @ExtendWith(RandomSeed.class)} to get the seed reported.
 */
public final class RandomSeed implements InvocationInterceptor
{
    public final static long SEED = Long.getLong("test.seed", System.nanoTime());

    /**
     * @param salt Per-test value (earlier fixed seed) to decorrelate tests
     */
    static Random random(long salt) {
        return new Random(SEED ^ salt);
    }

    @Override
    public void interceptTestMethod(Invocation<Void> invocation,
            ReflectiveInvocationContext<Method> invocationContext,
            ExtensionContext extensionContext)
        throws Throwable
    {
        try {
            invocation.proceed();
        } catch (Throwable t) {
            throw new AssertionError("[reproduce with -Dtest.seed="+SEED+"] "+t.getMessage(), t);
        }
    }
}
