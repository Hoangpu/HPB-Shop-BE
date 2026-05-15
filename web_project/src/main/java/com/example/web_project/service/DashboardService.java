package com.example.web_project.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.web_project.entity.Order;
import com.example.web_project.repository.OrderRepository;
import com.example.web_project.repository.ProductRepository;
import com.example.web_project.repository.UserRepository;

@Service
public class DashboardService {
    @Autowired
    private OrderRepository orderRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private ProductRepository productRepository;

    @Transactional(readOnly = true)
    public Map<String, Object> getDashboardData(String period) {
        Map<String, Object> data = new HashMap<>();
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime startOfMonth = now.withDayOfMonth(1).withHour(0).withMinute(0).withSecond(0).withNano(0);
        LocalDateTime periodStart = resolvePeriodStart(period, now);

        List<Order> completedOrders = orderRepository.findByStatus("completed");
        List<Order> completedOrdersInPeriod = orderRepository.findByStatusAndCreatedAtAfter("completed", periodStart);

        BigDecimal monthlyRevenue = calculateRevenueTotal(completedOrders, startOfMonth, false);
        BigDecimal vipMonthlyRevenue = calculateRevenueTotal(completedOrders, startOfMonth, true);
        BigDecimal revenueByPeriod = calculateRevenueTotal(completedOrdersInPeriod, periodStart, false);
        BigDecimal vipRevenueByPeriod = calculateRevenueTotal(completedOrdersInPeriod, periodStart, true);
        
        long newOrders = orderRepository.findAll().stream()
                .filter(o -> o.getCreatedAt().isAfter(startOfMonth)).count();
        
        long newCustomers = userRepository.findByRole("customer").stream()
                .filter(u -> u.getCreatedAt().isAfter(startOfMonth)).count();
        
        long totalOrders = orderRepository.count();
        long cancelledOrders = orderRepository.countByStatus("cancelled");
        double cancelRate = totalOrders > 0 ? (double) cancelledOrders / totalOrders * 100 : 0;

        data.put("monthlyRevenue", monthlyRevenue);
        data.put("vipMonthlyRevenue", vipMonthlyRevenue);
        data.put("revenueByPeriod", revenueByPeriod);
        data.put("vipRevenueByPeriod", vipRevenueByPeriod);
        data.put("period", normalizePeriod(period));
        data.put("newOrders", newOrders);
        data.put("newCustomers", newCustomers);
        data.put("cancelRate", Math.round(cancelRate * 10.0) / 10.0);

        //Biểu đồ & Danh sách
        data.put("latestOrders", orderRepository.findTop5ByOrderByCreatedAtDesc());
        data.put("lowStockProducts", productRepository.findByStockLessThan(5));
        data.put("revenueChart", buildRevenueChart(completedOrders, periodStart, false));
        data.put("vipRevenueChart", buildRevenueChart(completedOrders, periodStart, true));
        data.put("brandChart", orderRepository.getSalesByBrand());

        return data;
    }

        private BigDecimal calculateRevenueTotal(List<Order> orders, LocalDateTime startDate, boolean vipOnly) {
                if (orders == null || orders.isEmpty()) {
                        return BigDecimal.ZERO;
                }

                return orders.stream()
                                .filter(order -> order.getCreatedAt() != null && !order.getCreatedAt().isBefore(startDate))
                                .map(order -> calculateOrderItemRevenue(order, vipOnly))
                                .reduce(BigDecimal.ZERO, BigDecimal::add);
        }

        private List<Map<String, Object>> buildRevenueChart(List<Order> orders, LocalDateTime startDate, boolean vipOnly) {
                Map<LocalDate, BigDecimal> buckets = new LinkedHashMap<>();
                LocalDate startDateOnly = startDate.toLocalDate();
                LocalDate endDateOnly = LocalDate.now();

                for (LocalDate date = startDateOnly; !date.isAfter(endDateOnly); date = date.plusDays(1)) {
                        buckets.put(date, BigDecimal.ZERO);
                }

                if (orders != null) {
                        for (Order order : orders) {
                                if (order == null || order.getCreatedAt() == null || order.getCreatedAt().isBefore(startDate)) {
                                        continue;
                                }

                                LocalDate bucketDate = order.getCreatedAt().toLocalDate();
                                BigDecimal bucketValue = buckets.getOrDefault(bucketDate, BigDecimal.ZERO);
                                buckets.put(bucketDate, bucketValue.add(calculateOrderItemRevenue(order, vipOnly)));
                        }
                }

                List<Map<String, Object>> chart = new ArrayList<>();
                for (Map.Entry<LocalDate, BigDecimal> entry : buckets.entrySet()) {
                        Map<String, Object> point = new HashMap<>();
                        point.put("label", entry.getKey().toString());
                        point.put("value", entry.getValue());
                        chart.add(point);
                }
                return chart;
        }

        private BigDecimal calculateOrderItemRevenue(Order order, boolean vipOnly) {
                if (order == null || order.getOrderItems() == null || order.getOrderItems().isEmpty()) {
                        return BigDecimal.ZERO;
                }

                return order.getOrderItems().stream()
                                .filter(item -> item != null && item.getProduct() != null)
                                .filter(item -> Boolean.TRUE.equals(item.getProduct().getVip()) == vipOnly)
                                .map(item -> {
                                        BigDecimal unitPrice = item.getPriceAtPurchase();
                                        if (unitPrice == null && item.getProduct() != null) {
                                                unitPrice = item.getProduct().getPrice();
                                        }
                                        BigDecimal safeUnitPrice = unitPrice == null ? BigDecimal.ZERO : unitPrice;
                                        Integer quantity = item.getQuantity();
                                        int safeQuantity = quantity == null ? 0 : quantity;
                                        return safeUnitPrice.multiply(BigDecimal.valueOf(safeQuantity));
                                })
                                .reduce(BigDecimal.ZERO, BigDecimal::add);
        }

        private String normalizePeriod(String period) {
                String safePeriod = period == null ? "month" : period.toLowerCase();
                if ("day".equals(safePeriod) || "week".equals(safePeriod) || "month".equals(safePeriod)) {
                        return safePeriod;
                }
                return "month";
        }

        private LocalDateTime resolvePeriodStart(String period, LocalDateTime now) {
                String safePeriod = normalizePeriod(period);
                if ("day".equals(safePeriod)) {
                        return LocalDate.now().atStartOfDay();
                }
                if ("week".equals(safePeriod)) {
                        return LocalDate.now().minusDays(6).atStartOfDay();
                }
                return now.withDayOfMonth(1).withHour(0).withMinute(0).withSecond(0).withNano(0);
        }
}