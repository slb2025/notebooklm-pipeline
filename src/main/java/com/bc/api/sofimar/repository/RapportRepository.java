package com.bc.api.sofimar.repository;

import com.bc.api.sofimar.model.entity.Rapport;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface RapportRepository extends JpaRepository<Rapport, Long> {

    @EntityGraph(attributePaths = {
            "navire",
            "navire.categorie",
            "navire.site",
            "navire.site.client",
            "expert"
    })
    @Query("SELECT r FROM Rapport r ORDER BY r.dateCreation DESC")
    List<Rapport> findAllSummaries();
}
