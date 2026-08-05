package com.apistation.order.api;

public interface OrderFunds {

    OrderFundResult debit(String orderNo);

    OrderFundResult unfreeze(String orderNo);

    OrderFundResult refund(String orderNo);
}
