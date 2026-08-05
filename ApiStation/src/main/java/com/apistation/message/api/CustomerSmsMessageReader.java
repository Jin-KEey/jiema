package com.apistation.message.api;

public interface CustomerSmsMessageReader {

    CustomerSmsMessagePage getOwned(CustomerSmsMessageQuery query);
}
