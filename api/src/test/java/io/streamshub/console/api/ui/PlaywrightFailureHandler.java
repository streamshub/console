package io.streamshub.console.api.ui;

import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.LifecycleMethodExecutionExceptionHandler;
import org.junit.jupiter.api.extension.TestExecutionExceptionHandler;

class PlaywrightFailureHandler implements TestExecutionExceptionHandler, LifecycleMethodExecutionExceptionHandler {

    @Override
    public void handleTestExecutionException(ExtensionContext context, Throwable throwable) throws Throwable {
        handleException(context, throwable);
    }

    @Override
    public void handleBeforeEachMethodExecutionException(ExtensionContext context, Throwable throwable)
            throws Throwable {
        handleException(context, throwable);
    }

    @Override
    public void handleAfterEachMethodExecutionException(ExtensionContext context, Throwable throwable)
            throws Throwable {
        handleException(context, throwable);
    }

    private static void handleException(ExtensionContext context, Throwable throwable) throws Throwable {
        markFailed(context);
        throw throwable;
    }

    private static void markFailed(ExtensionContext context) {
        context.getTestInstance().ifPresent(instance -> {
            if (instance instanceof UITestBase testBase) {
                testBase.testFailed = true;
            }
        });
    }
}