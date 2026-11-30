package com.repointelligence.analysis.application;

import com.repointelligence.analysis.api.AnalysisRunDTO;
import com.repointelligence.analysis.events.RunEvent;
import com.repointelligence.analysis.events.RunEventLog;
import com.repointelligence.common.model.RunStatus;
import java.io.IOException;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Streams a run's live log over Server-Sent Events. Events carry their sequence number as the SSE id, so a browser's
 * automatic reconnect (Last-Event-ID) replays exactly what it missed. The analysis thread only puts an event on a
 * bounded queue; a virtual thread per stream does the (possibly slow) network writes, so a slow or stuck client can
 * never delay an analysis. The stream ends after the finished event, after the timeout, or when the client leaves.
 */
@Service
public class RunEventStreamService {

	private static final Logger log = LoggerFactory.getLogger(RunEventStreamService.class);

	static final Duration MAX_STREAM = Duration.ofMinutes(30);

	static final Duration HEARTBEAT = Duration.ofSeconds(15);

	static final int QUEUE_CAPACITY = 1000;

	private final RunEventLog events;

	private final AnalysisRunService runs;

	public RunEventStreamService(RunEventLog events, AnalysisRunService runs) {
		this.events = events;
		this.runs = runs;
	}

	/** 404 for an unknown run. {@code afterSeq} is 0 to start from the oldest retained event. */
	public SseEmitter stream(UUID runId, long afterSeq) {
		AnalysisRunDTO run = runs.get(runId);
		boolean ended = run.status() != RunStatus.QUEUED && run.status() != RunStatus.INGESTING
				&& run.status() != RunStatus.ANALYZING;
		if (ended && !events.finished(runId)) {
			// a run that ended before this process saw it (restart, or cancelled while queued): close the stream cleanly
			events.publish(runId, RunEvent.Kind.RUN, RunEvent.Level.INFO,
					"Analysis finished: " + run.status() + " (no live log was recorded for this run)", null, "FINISHED",
					null, null);
		}
		SseEmitter emitter = new SseEmitter(MAX_STREAM.toMillis());
		BlockingQueue<RunEvent> queue = new LinkedBlockingQueue<>(QUEUE_CAPACITY);
		AtomicBoolean overflow = new AtomicBoolean();
		RunEventLog.Subscription subscription = events.subscribe(runId, Math.max(0, afterSeq), event -> {
			if (!queue.offer(event)) {
				overflow.set(true);
			}
		});
		Thread writer = Thread.ofVirtual().name("run-events-" + runId).unstarted(() -> pump(emitter, queue, overflow));
		Runnable stop = () -> {
			subscription.close();
			writer.interrupt();
		};
		emitter.onCompletion(stop);
		emitter.onTimeout(() -> {
			stop.run();
			emitter.complete();
		});
		emitter.onError(error -> stop.run());
		writer.start();
		return emitter;
	}

	private void pump(SseEmitter emitter, BlockingQueue<RunEvent> queue, AtomicBoolean overflow) {
		try {
			while (!Thread.currentThread().isInterrupted()) {
				RunEvent event = queue.poll(HEARTBEAT.toSeconds(), TimeUnit.SECONDS);
				if (overflow.get()) {
					// the client fell too far behind: end the stream, its reconnect replays from the last id it got
					emitter.complete();
					return;
				}
				if (event == null) {
					emitter.send(SseEmitter.event().comment("keep-alive"));
					continue;
				}
				emitter.send(SseEmitter.event().id(Long.toString(event.seq())).name("run-event").data(event));
				if (event.terminal()) {
					emitter.complete();
					return;
				}
			}
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
		}
		catch (IOException | IllegalStateException ex) {
			log.debug("A live log stream ended: {}", ex.getClass().getSimpleName());
		}
	}

}
