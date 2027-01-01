package com.baba.repository;
import com.baba.entity.RegistrationCode;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.util.*;
public interface RegistrationCodeRepository extends JpaRepository<RegistrationCode,Long> {
 @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select c from RegistrationCode c where c.codeHash=:hash")
 Optional<RegistrationCode> lockByHash(@Param("hash") String hash);
 @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select c from RegistrationCode c where c.id=:id")
 Optional<RegistrationCode> lockById(@Param("id") Long id);
 @Modifying @Query("update RegistrationCode c set c.createdBy=null where c.createdBy.id=:id")
 int detachCreator(@Param("id") Long id);
 List<RegistrationCode> findAllByOrderByCreatedAtDesc();

 @Query("select c from RegistrationCode c where (:keyword = '' " +
  "or lower(coalesce(c.label, '')) like lower(concat('%', :keyword, '%')) " +
  "or cast(c.id as string) like concat('%', :keyword, '%')) " +
  "order by c.createdAt desc, c.id desc")
 org.springframework.data.domain.Page<RegistrationCode> searchPage(@Param("keyword") String keyword,
  org.springframework.data.domain.Pageable pageable);
}
