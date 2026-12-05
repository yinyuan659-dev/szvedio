package com.example.aidevicecontrol.repository;

import com.example.aidevicecontrol.entity.SrtNode;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface SrtNodeRepository extends JpaRepository<SrtNode, Long> {

    List<SrtNode> findAllByOrderByPriorityAscIdAsc();

    List<SrtNode> findByEnabledTrueOrderByPriorityAscIdAsc();
}
