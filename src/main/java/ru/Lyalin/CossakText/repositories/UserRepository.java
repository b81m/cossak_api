package ru.Lyalin.CossakText.repositories;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.repository.CrudRepository;
import org.springframework.stereotype.Repository;
import ru.Lyalin.CossakText.entities.User;

import java.util.List;
import java.util.Optional;

@Repository
public interface UserRepository extends CrudRepository<User, Long> {
    @EntityGraph(attributePaths = "institution")
    User findByUsername(String username);

    boolean existsByUsername(String username);

    boolean existsByEmail(String email);

    @EntityGraph(attributePaths = "institution")
    List<User> findByInstitution_IdOrderByIdAsc(Long institutionId);

    @EntityGraph(attributePaths = "institution")
    Optional<User> findByIdAndInstitution_Id(Long id, Long institutionId);
}
