package tech.illuin.pipeline.execution.phase.impl;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

/**
 * The threads a pipeline has next to the one that runs it, for its asynchronous sinks and for the components that run over several results at the same time.
 *
 * @author Pierre Lecerf (pierre.lecerf@illuin.tech)
 */
public final class PipelineExecutor implements Executor, AutoCloseable
{
    private final String pipelineId;
    /* Beware of using a ForkJoinPool, it does not play nice with the Spring ClassLoader ; if absolutely needed a custom ForkJoinWorkerThreadFactory would be required. */
    private final Executor executor;
    private final int maxParallelism;
    private final Tracer tracer;

    private static final Logger logger = LoggerFactory.getLogger(PipelineExecutor.class);

    /**
     * @param executor closed along with the pipeline if it is an {@link ExecutorService}
     */
    public PipelineExecutor(String pipelineId, Executor executor, int maxParallelism, Tracer tracer)
    {
        this.pipelineId = pipelineId;
        this.executor = executor;
        this.maxParallelism = maxParallelism;
        this.tracer = tracer;
    }

    /**
     * Runs a task with the MDC and the span of the calling thread.
     */
    @Override
    public void execute(Runnable task)
    {
        Map<String, String> mdc = MDC.getCopyOfContextMap();
        Span span = this.tracer.currentSpan();
        this.executor.execute(() -> {
            Map<String, String> previous = MDC.getCopyOfContextMap();
            setMDC(mdc);
            try (Tracer.SpanInScope scope = this.tracer.withSpan(span)) {
                task.run();
            }
            finally {
                setMDC(previous);
            }
        });
    }

    /**
     * Runs tasks at the same time, and returns once those that have started are over.
     * The calling thread takes its share, so that it goes on when the executor is busy, closed, or the one it runs on.
     * <p>
     * No other task starts once one has failed or is the last. If the calling thread is interrupted, so are the tasks.
     *
     * @param maxParallelism how many of them can run at the same time, if that is less than what the pipeline allows
     * @param isLast whether what comes after a task is useless, given what it returned. It isn't expected to throw
     * @return what each task returned or threw, in order. It ends with the first one that failed or is the last: what comes after may not have run
     */
    public <T> List<Callable<T>> runAll(List<Callable<T>> tasks, int maxParallelism, Predicate<T> isLast)
    {
        List<FutureTask<T>> futures = tasks.stream().map(FutureTask::new).toList();
        AtomicInteger next = new AtomicInteger();
        Semaphore over = new Semaphore(0);
        Runnable worker = () -> {
            for (int i = next.getAndIncrement(); i < futures.size(); i = next.getAndIncrement())
            {
                FutureTask<T> future = futures.get(i);
                future.run();
                /* If this is the calling thread, the tasks of the others have to stop as well */
                if (future.state() == Future.State.FAILED && future.exceptionNow() instanceof InterruptedException)
                    Thread.currentThread().interrupt();
                /* The tasks that come before have all started, the ones that nobody took yet are left out */
                if (future.state() != Future.State.SUCCESS || isLast.test(future.resultNow()))
                    over.release(Math.max(0, futures.size() - next.getAndSet(futures.size())));
                over.release();
            }
        };

        this.submit(worker, Math.min(futures.size(), Math.min(this.maxParallelism, maxParallelism)) - 1);
        worker.run();
        awaitAll(futures, over);
        return futures.stream().<Callable<T>>map(future -> () -> getOutcome(future)).toList();
    }

    private void submit(Runnable worker, int times)
    {
        try {
            for (int i = 0; i < times; i++)
                this.execute(worker);
        }
        catch (RejectedExecutionException e) {
            logger.debug("{} executor is full or closed, the run goes on with the threads it has: {}", this.pipelineId, e.getMessage());
        }
    }

    /* A task can't outlive the run of its pipeline, even when that one is interrupted */
    private static void awaitAll(List<? extends Future<?>> futures, Semaphore over)
    {
        try {
            over.acquire(futures.size());
        }
        catch (InterruptedException e) {
            futures.forEach(future -> future.cancel(true));
            over.acquireUninterruptibly(futures.size());
            /* If all tasks were over already, whatever comes next is what gets interrupted */
            Thread.currentThread().interrupt();
        }
    }

    private static <T> T getOutcome(Future<T> future) throws Exception
    {
        if (future.state() == Future.State.SUCCESS)
            return future.resultNow();

        Throwable failure = future.state() == Future.State.FAILED ? future.exceptionNow() : new InterruptedException("Interrupted while tasks were running");
        /* By convention, a thread that throws this exception isn't marked as interrupted anymore */
        if (failure instanceof InterruptedException)
            Thread.interrupted();
        if (failure instanceof Error error)
            throw error;
        throw (Exception) failure;
    }

    private static void setMDC(Map<String, String> mdc)
    {
        if (mdc == null)
            MDC.clear();
        else
            MDC.setContextMap(mdc);
    }

    /**
     * Doesn't wait for the tasks that are still running, that is up to whoever submitted them.
     */
    @Override
    public void close()
    {
        if (this.executor instanceof ExecutorService service)
            service.shutdown();
    }
}
