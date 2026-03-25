package com.example.web_project.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.example.web_project.entity.OrderItem;

@Repository
public interface OrderItemRepository extends JpaRepository<OrderItem, Integer> {
    // Lấy danh sách sản phẩm thuộc về 1 đơn hàng cụ thể
    List<OrderItem> findByOrder_OrderId(Integer orderId);
}