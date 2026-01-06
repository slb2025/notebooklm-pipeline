package com.bc.api.sofimar.model.entity;

import com.bc.api.sofimar.model.enums.DelaiPrevuType;
import com.fasterxml.jackson.annotation.JsonBackReference;
import jakarta.persistence.*;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;

/**
 * Représente une observation unitaire ("Constat") relevée par l'expert.
 * <p>
 * Cette entité est le pivot des calculs et de la gestion temporelle.
 * Référentiel implémenté :
 * <ul>
 * <li>Section 1 : Règles de calcul unitaire ([R1.1], [R1.2], [R1.5])</li>
 * <li>Section 3 : Règles de gestion temporelle ([R3.2] à [R3.6])</li>
 * </ul>
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
public class Constat {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(columnDefinition = "TEXT")
    private String recommandation;

    // [R1.1] Score du Constat (Probabilité)
    // Contrainte : Entier obligatoire entre 1 et 8.
    @Min(1)
    @Max(8)
    private Integer probabilite;

    // [R1.1] Score du Constat (Gravité)
    // Contrainte : Entier obligatoire entre 1 et 8.
    @Min(1)
    @Max(8)
    private Integer gravite;

    // [R1.1] Résultat calculé et persisté (P x G)
    // Stocké pour figer la valeur au moment du verrouillage [R4.2].
    private Integer scoreConstat;

    // [R1.2] Distinction soldé/non-soldé
    // Si VRAI : le constat est exclu du calcul de la moyenne du domaine.
    private Boolean estSolde = false;

    // [R3.6] Remarque soldée
    // Si estSolde = VRAI, cette date devient techniquement obligatoire (vérifié par Validator).
    private LocalDate dateClotureReelle;

    // [R3.3] Saisie de 1ère émission
    // Par défaut : Date du jour (création), modifiable par l'expert.
    // [R3.2] Devient obligatoire si le constat est critique ([R1.5]).
    private LocalDate datePremiereEmission = LocalDate.now();

    // [R3.4] Date limite (Type de délai)
    // Permet de gérer les cas textuels : "Immédiat", "Action continue", ou "Date Fixe".
    @Enumerated(EnumType.STRING)
    @Column(name = "delai_prevu_type", length = 50)
    private DelaiPrevuType delaiPrevuType = DelaiPrevuType.DATE_FIXE;

    // [R3.4] & [R3.5] Date souhaitée de résolution
    // Rempli uniquement si delaiPrevuType == DATE_FIXE.
    // Doit être postérieure à datePremiereEmission (Cohérence [R3.5]).
    private LocalDate dateSouhaiteeResolution;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "evaluation_domaine_id")
    @JsonBackReference
    private EvaluationDomaine evaluationDomaine;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "sous_domaine_id")
    private SousDomaine sousDomaine;

    /**
     * Applique la formule de calcul unitaire [R1.1].
     * <p>
     * Formule : Score = Probabilité x Gravité.
     * Si les entrées sont nulles (État Vierge), le score est NULL.
     * la base de données ne contiendra jamais de score incohérent avec P et G.
     */
    public void updateScore() {
        if (this.probabilite != null && this.gravite != null) {
            this.scoreConstat = this.probabilite * this.gravite;
        } else {
            // Reset du score pour garantir l'intégrité si l'expert efface une saisie
            this.scoreConstat = null;
        }
    }

    /**
     * Détermine si le constat dépasse le seuil de criticité [R1.5].
     * <p>
     * Règle : Un constat est critique si son score (P x G) est strictement supérieur à 8.
     * Cette méthode est utilisée par le Validator pour déclencher les obligations de dates [R3.2].
     *
     * @return true si critique, false sinon.
     */
    public boolean isHighRisk() {
        return this.scoreConstat != null && this.scoreConstat > 8;
    }

    /**
     * Hook JPA pour garantir que le score est toujours recalculé avant persistence.
     * Sécurité supplémentaire pour [R1.1].
     */
    @PrePersist
    @PreUpdate
    private void beforeSave() {
        updateScore();
    }
}
