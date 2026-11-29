package com.cognexa.dataaccess.repository;

import com.cognexa.dataaccess.entity.CommunityEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface CommunityRepository extends JpaRepository<CommunityEntity, UUID> {
}
