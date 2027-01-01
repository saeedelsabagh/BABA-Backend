package com.baba.repository;
import com.baba.entity.User;
import com.baba.enums.Role;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.util.Optional;
import java.util.List;
import jakarta.persistence.LockModeType;
public interface UserRepository extends JpaRepository<User,Long> {
 @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select u from User u where u.role=com.baba.enums.Role.ADMIN order by u.id")
 List<User> lockAdministrators();
 @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select u from User u where u.id=:id")
 Optional<User> lockById(@Param("id") Long id);
 Optional<User> findByEmail(String email);
 boolean existsByEmail(String email);
 boolean existsByRole(Role role);
 @Modifying @Query("update User u set u.tokenVersion=u.tokenVersion+1 where u.id=:id") int revokeTokens(@Param("id") Long id);

 @org.springframework.data.jpa.repository.Query("select u from User u where (:keyword = '' " +
  "or lower(coalesce(u.name, '')) like lower(concat('%', :keyword, '%')) " +
  "or lower(coalesce(u.email, '')) like lower(concat('%', :keyword, '%')) " +
  "or cast(u.id as string) like concat('%', :keyword, '%')) order by u.id asc")
 org.springframework.data.domain.Page<User> searchPage(@Param("keyword") String keyword,
  org.springframework.data.domain.Pageable pageable);
}
