package com.apistation.order.api;

public interface OrderMessageCompletion {

    OrderMessageCompletionResult complete(OrderMessageCompletionCommand command);
}
