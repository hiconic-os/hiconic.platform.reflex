// ============================================================================
// Copyright BRAINTRIBE TECHNOLOGY GMBH, Austria, 2002-2022
// Licensed under the Apache License, Version 2.0
// ============================================================================
package hiconic.rx.platform.wire;

import com.braintribe.gm.model.reason.Reason;
import com.braintribe.gm.model.reason.ReasonBoundary;
import com.braintribe.gm.model.reason.ReasonException;
import com.braintribe.gm.model.reason.Reasons;
import com.braintribe.gm.model.reason.UnsatisfiedMaybeTunneling;
import com.braintribe.gm.model.reason.essential.InternalError;
import com.braintribe.wire.api.context.InstancePath;
import com.braintribe.wire.api.context.WireExceptionContext;

/** Bridges Wire's exception-neutral failure hook to RX's reason-aware startup boundary. */
public final class RxWireExceptionHandling {
	private RxWireExceptionHandling() {
	}

	public static Throwable transform(Throwable failure, InstancePath path) {
		if (failure instanceof UnsatisfiedMaybeTunneling && !ReasonBoundary.isActive())
			return new ReasonException(((UnsatisfiedMaybeTunneling) failure).whyUnsatisfied());
		return failure;
	}

	public static Reason reasonFrom(Throwable throwable) {
		for (Throwable cause = throwable; cause != null; cause = cause.getCause()) {
			Reason reason = null;
			if (cause instanceof UnsatisfiedMaybeTunneling)
				reason = ((UnsatisfiedMaybeTunneling) cause).whyUnsatisfied();
			else if (cause instanceof ReasonException)
				reason = ((ReasonException) cause).getReason();

			if (reason != null)
				return contextualize(reason, cause);
		}
		return null;
	}

	private static Reason contextualize(Reason reason, Throwable failure) {
		WireExceptionContext context = WireExceptionContext.find(failure);
		if (context == null || context.path().isEmpty())
			return reason;

		return Reasons.build(InternalError.T) //
				.text("Wire bean initialization failed at " + context.path()) //
				.cause(reason) //
				.toReason();
	}
}
