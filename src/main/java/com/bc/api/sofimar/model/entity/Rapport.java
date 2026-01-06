package com.bc.api.sofimar.model.entity;

import com.bc.api.sofimar.model.enums.NoteLettre;
import com.bc.api.sofimar.model.enums.RapportStatut;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.Fetch;
import org.hibernate.annotations.FetchMode;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Entité Racine (Aggregate Root) représentant le Rapport d'Expertise.
 * <p>
 * Cette entité centralise le cycle de vie, les résultats consolidés et le contexte de l'expertise.
 * Référentiel implémenté :
 * <ul>
 * <li>Section 1 : Score global et Note générale ([R1.4])</li>
 * <li>Section 4 : Cycle de vie et statuts ([R4.1], [R4.2])</li>
 * <li>Section 5 : Hiérarchie Client > Site > Navire ([R5.2])</li>
 * </ul>
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@JsonIgnoreProperties({"hibernateLazyInitializer", "handler"})
public class Rapport {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // Référence métier unique (ex: "SOF-2025-001")
    @Column(unique = true, nullable = false, length = 50)
    private String reference;

    // [R4.1] État initial de vacuité : Le statut par défaut est BROUILLON.
    // [R4.2] Immuabilité : Ce champ pilote le verrouillage (Lecture seule en ENREGISTRE_VERROUILLE).
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    @Builder.Default
    private RapportStatut statut = RapportStatut.BROUILLON;

    // [R1.4] Score Global du rapport
    // Calcul : Moyenne arithmétique des scores des 8 domaines (hors N/A).
    // Figé lors du verrouillage pour garantir l'intégrité du document généré.
    @Column(name = "score_global", precision = 19, scale = 2)
    private BigDecimal scoreGlobal;

    // [R2.1] Note Générale (Lettre A-E)
    // Dérivée directement du scoreGlobal selon le barème de notation.
    @Enumerated(EnumType.STRING)
    @Column(name = "note_generale", length = 1)
    private NoteLettre noteGenerale;

    // [R3.3] Date de référence de l'expertise
    // Sert de valeur par défaut pour la "Date de 1ère émission" des constats.
    @Column(name = "date_expertise")
    private LocalDateTime dateExpertise;

    @Column(name = "date_creation", nullable = false, updatable = false)
    @Builder.Default
    private LocalDateTime dateCreation = LocalDateTime.now();

    // [R5.2] Hiérarchie Client
    // Point d'ancrage obligatoire : Le rapport appartient à un Navire,
    // qui appartient à un Site, qui appartient à un Client.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "navire_id", nullable = false)
    private Navire navire;

    // [R5.1] Unicité de l'expert créateur
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "expert_id", nullable = false)
    private Expert expert;

    // [R1.3] & [R3.1] Liste des évaluations par domaine
    // Source de données pour le calcul du Radar. Doit contenir 8 éléments pour être complet [R3.1].
    @OneToMany(mappedBy = "rapport", cascade = CascadeType.ALL, orphanRemoval = true)
    @Fetch(FetchMode.SUBSELECT) // Optimisation : charge les évaluations en 1 seule requête secondaire
    @Builder.Default
    private List<EvaluationDomaine> evaluations = new ArrayList<>();

    // [R7.x] Annexes et Médias (Placeholder)
    @OneToMany(mappedBy = "rapport", cascade = CascadeType.ALL, orphanRemoval = true)
    @Fetch(FetchMode.SUBSELECT) // Évite le MultipleBagFetchException (conflit avec evaluations)
    @Builder.Default
    private List<FichierMedia> annexes = new ArrayList<>();
}
