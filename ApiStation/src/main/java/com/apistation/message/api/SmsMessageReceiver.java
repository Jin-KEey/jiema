package com.apistation.message.api;

public interface SmsMessageReceiver {

    ReceiveSmsResult receive(ReceiveSmsCommand command);
}
