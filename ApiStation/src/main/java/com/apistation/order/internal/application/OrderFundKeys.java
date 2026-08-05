package com.apistation.order.internal.application;

final class OrderFundKeys {

    private OrderFundKeys() {
    }

    static String freeze(String orderNo) {
        return "ORDER:FREEZE:" + orderNo;
    }

    static String debit(String orderNo) {
        return "ORDER:DEBIT:" + orderNo;
    }

    static String unfreeze(String orderNo) {
        return "ORDER:UNFREEZE:" + orderNo;
    }

    static String refund(String orderNo) {
        return "ORDER:REFUND:" + orderNo;
    }
}
