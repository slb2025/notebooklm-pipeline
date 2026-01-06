package com.bc.api.sofimar.model.entity;

import com.bc.api.sofimar.model.enums.NoteLettre;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonManagedReference;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * Entité d'agrégation représentant la performance d'un Navire sur un Domaine technique précis.
 * <p>
 * Elle porte les résultats des calculs intermédiaires avant consolidation globale.
 * Référentiel implémenté :
 * <ul>
 * <li>Section 1 : Logique d'états (Standard, RAS, N/A) et calcul pondéré ([R1.3])</li>
 * <li>Section 2 : Système de notation et projection Radar ([R2.1], [R2.2])</li>
 * </ul>
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@JsonIgnoreProperties({"hibernateLazyInitializer", "handler"})
public class EvaluationDomaine {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // [R1.3] État "RAS" (Rien à Signaler / Aucun constat relevé)
    // Si TRUE : Force le calcul du score pondéré à 1.0 (Note A).
    // Mutuellement exclusif avec isNotApplicable.
    @Builder.Default
    private Boolean isAucunConstatReleve = false;

    // [R1.3] État "N/A" (Non Applicable)
    // Si TRUE : Le scoreMoyenPondere devient NULL.
    // Conséquence : Le domaine est exclu du calcul du Score Global du rapport [R1.4].
    @Builder.Default
    private Boolean isNotApplicable = false;

    // [R1.3] Résultat de la moyenne pondérée (Formule de calcul)
    // Contient la valeur précise (ex: 12.4) utilisée pour déterminer la lettre.
    // Calcul : Σ(Pi × Gi × Coeffi) / ΣCoeff_Actifs
    private BigDecimal scoreMoyenPondere;

    // [R2.1] Correspondance Lettre (Système de notation)
    // Déterminée à partir du scoreMoyenPondere (ex: [8.1 - 32.0] -> C).
    @Enumerated(EnumType.STRING)
    private NoteLettre noteLettre;

    // [R2.2] Projection Radar (Entier pour le Front-End)
    // Valeur de mapping : 5=A, 4=B, 3=C, 2=D, 1=E.
    // Si scoreMoyenPondere est NULL (N/A ou Vierge), vaut 0 pour maintenir l'axe.
    private Integer scoreRadar;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "rapport_id")
    @JsonIgnore // Empêche la boucle infinie de sérialisation JSON
    private Rapport rapport;

    // Lien vers le référentiel technique (Libellé, Code, etc.)
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "domaine_id")
    private Domaine domaine;

    // Liste des saisies unitaires contribuant à la moyenne pondérée [R1.3]
    @OneToMany(mappedBy = "evaluationDomaine", cascade = CascadeType.ALL)
    @JsonManagedReference // Pilote la sérialisation vers les enfants
    @Builder.Default
    private List<Constat> constats = new ArrayList<>();
}
