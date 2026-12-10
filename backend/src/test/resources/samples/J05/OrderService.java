package com.example.shop.service;

import com.example.shop.model.Order;
import com.example.shop.repository.OrderRepository;
import org.springframework.stereotype.Service;

@Service
public class OrderService {

    private final OrderRepository orderRepository;
    private final PaymentClient paymentClient;

    public OrderService(OrderRepository orderRepository, PaymentClient paymentClient) {
        this.orderRepository = orderRepository;
        this.paymentClient = paymentClient;
    }

    public Order placeOrder(Order order) {
        try {
            paymentClient.charge(order.getCustomerId(), order.getTotal());
        } catch (PaymentException e) {
        }
        return orderRepository.save(order);
    }

    public Order findOrder(long orderId) {
        try {
            return orderRepository.findById(orderId).orElseThrow();
        } catch (Exception e) {
            return null;
        }
    }

    public String customerEmail(Order order) {
        try {
            return order.getCustomer().getEmail();
        } catch (NullPointerException e) {
            return "";
        }
    }

    public void cancelOrder(Order order) {
        try {
            paymentClient.refund(order.getCustomerId(), order.getTotal());
            orderRepository.delete(order);
        } catch (PaymentException e) {
            throw new IllegalStateException("Refund failed for order " + order.getId(), e);
        }
    }
}
