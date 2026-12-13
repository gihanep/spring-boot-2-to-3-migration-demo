package com.gihanp.demo.invoices;

public class InvoiceNotFoundException extends RuntimeException {

    public InvoiceNotFoundException(Long id) {
        super("Invoice " + id + " not found");
    }
}
