package com.example.web_project.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.web_project.entity.CartItem;
import com.example.web_project.entity.Order;
import com.example.web_project.entity.OrderItem;
import com.example.web_project.entity.Product;
import com.example.web_project.repository.CartRepository;
import com.example.web_project.repository.OrderRepository;
import com.example.web_project.repository.ProductRepository;

@Service
public class OrderService {

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private ProductRepository productRepository;
    
    @Autowired 
    private CartRepository cartRepository;

    @Autowired
    private CartService cartService;

    @Transactional
    public Order placeOrder(Order order) {
        // 1. Lưu thông tin đơn hàng tổng quát
        Order savedOrder = orderRepository.save(order);

        // 2. Duyệt qua từng món hàng trong đơn để trừ kho
        for (OrderItem item : order.getOrderItems()) {
            var product = item.getProduct();
            // Cập nhật số lượng tồn kho mới
            product.setStock(product.getStock() - item.getQuantity());
            productRepository.save(product);
        }

        return savedOrder;
    }

    // 1. Lấy tất cả đơn hàng (Admin xem)
    public List<Order> getAllOrders() {
        return orderRepository.findAll();
    }

    // 2. Lọc đơn theo trạng thái
    public List<Order> getOrdersByStatus(String status) {
        return orderRepository.findByStatus(status);
    }

    // 3. Cập nhật trạng thái và xử lý hoàn kho nếu hủy đơn
    @Transactional
    public Order updateStatus(Integer id, String newStatus) {
        Order order = orderRepository.findById(id).orElseThrow();
        String oldStatus = order.getStatus();

        // Nếu đơn hàng bị hủy (cancelled) mà trước đó chưa hủy, hoàn lại kho
        if (newStatus.equalsIgnoreCase("cancelled") && !oldStatus.equalsIgnoreCase("cancelled")) {
            for (OrderItem item : order.getOrderItems()) {
                Product product = item.getProduct();
                product.setStock(product.getStock() + item.getQuantity());
                productRepository.save(product);
            }
        }
        
        order.setStatus(newStatus);
        return orderRepository.save(order);
    }

    // 4. Lấy thống kê đơn hàng cho Dashboard
    public Map<String, Object> getOrderStats() {
        Map<String, Object> stats = new HashMap<>();
        stats.put("totalOrders", orderRepository.count());
        stats.put("pendingOrders", orderRepository.countByStatus("pending"));
        // Tính tổng doanh thu từ các đơn hàng đã hoàn thành
        BigDecimal revenue = orderRepository.findByStatus("completed").stream()
                .map(Order::getTotalPrice)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        stats.put("revenue", revenue);
        return stats;
    }

    @Transactional
    public Order checkoutFromCart(Integer userId, String paymentMethod, String address, String phone) {
        // 1. Lấy danh sách hàng trong giỏ
        List<CartItem> cartItems = cartRepository.findByUser_UserId(userId);
        if (cartItems.isEmpty()) throw new RuntimeException("Giỏ hàng trống!");

        // 2. Tạo đơn hàng mới
        Order order = new Order();
        order.setUser(cartItems.get(0).getUser());
        order.setPaymentMethod(paymentMethod);
        order.setShippingAddress(address);
        order.setPhone(phone);
        order.setShippingFee(new BigDecimal(50000)); // Fix cứng hoặc tính toán theo vùng
        order.setStatus("pending");

        BigDecimal subtotal = BigDecimal.ZERO;
        List<OrderItem> orderItems = new ArrayList<>();

        // 3. Chuyển từ CartItem sang OrderItem
        for (CartItem cartItem : cartItems) {
            Product product = cartItem.getProduct();
            
            // Kiểm tra kho trước khi trừ
            if (product.getStock() < cartItem.getQuantity()) {
                throw new RuntimeException("Sản phẩm " + product.getName() + " không đủ hàng!");
            }

            // Trừ kho
            product.setStock(product.getStock() - cartItem.getQuantity());
            productRepository.save(product);

            // Tạo chi tiết đơn hàng
            OrderItem orderItem = new OrderItem();
            orderItem.setOrder(order);
            orderItem.setProduct(product);
            orderItem.setQuantity(cartItem.getQuantity());
            orderItem.setPriceAtPurchase(product.getPrice()); // Lưu giá tại thời điểm mua
            
            orderItems.add(orderItem);
            subtotal = subtotal.add(product.getPrice().multiply(new BigDecimal(cartItem.getQuantity())));
        }

        order.setTotalPrice(subtotal.add(order.getShippingFee()));
        order.setOrderItems(orderItems);

        // 4. Lưu đơn hàng và Xóa giỏ hàng sau khi mua xong
        Order savedOrder = orderRepository.save(order);
        cartRepository.deleteByUser_UserId(userId);

        return savedOrder;
    }

    // 5. Lấy lịch sử đơn hàng của khách hàng
    public List<Order> getMyOrders(Integer userId, String status, String keyword) {
        if (keyword != null && !keyword.isEmpty()) {
            return orderRepository.searchMyOrders(userId, keyword); // Tìm kiếm
        }
        if (status != null && !status.equalsIgnoreCase("all")) {
            return orderRepository.findByUser_UserIdAndStatusOrderByCreatedAtDesc(userId, status); // Lọc theo Tab
        }
        return orderRepository.findByUser_UserIdOrderByCreatedAtDesc(userId); // Tab "Tất cả"
    }

    // Logic Hủy đơn hàng
    @Transactional
    public void cancelOrder(Integer orderId) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new RuntimeException("Không tìm thấy đơn hàng"));

        // Chỉ cho phép hủy khi đơn ở trạng thái 'pending'
        if (!order.getStatus().equalsIgnoreCase("pending")) {
            throw new RuntimeException("Chỉ có thể hủy đơn hàng đang chờ xác nhận!");
        }

        // 1. Hoàn lại số lượng vào kho
        for (OrderItem item : order.getOrderItems()) {
            Product product = item.getProduct();
            product.setStock(product.getStock() + item.getQuantity());
            productRepository.save(product);
        }

        // 2. Cập nhật trạng thái thành 'cancelled'
        order.setStatus("cancelled");
        orderRepository.save(order);
    }

    @Transactional
    public void reorder(Integer orderId) {
        // 1. Tìm lại đơn hàng cũ
        Order oldOrder = orderRepository.findById(orderId)
                .orElseThrow(() -> new RuntimeException("Không tìm thấy đơn hàng cũ"));

        // 2. Duyệt qua từng món trong đơn cũ
        for (OrderItem item : oldOrder.getOrderItems()) {
            // Bỏ ngược vào giỏ hàng của User đó
            cartService.addToCart(oldOrder.getUser(), item.getProduct(), item.getQuantity());
        }
    }
}