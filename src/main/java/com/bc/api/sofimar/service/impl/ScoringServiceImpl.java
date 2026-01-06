package com.bc.api.sofimar.service.impl;

import com.bc.api.sofimar.mapper.GradeMapper;
import com.bc.api.sofimar.model.entity.Constat;
import com.bc.api.sofimar.model.entity.EvaluationDomaine;
import com.bc.api.sofimar.model.entity.Rapport;
import com.bc.api.sofimar.model.enums.NoteLettre;
import com.bc.api.sofimar.service.ScoringService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Objects;

/**
 * Moteur de calcul des scores et des notations du rapport.
 * <p>
 * Référentiel implémenté :
 * <ul>
 * <li>Section 1 : Règles de calcul ([R1.1] à [R1.4])</li>
 * <li>Section 2 : Système de notation et projection Radar ([R2.1], [R2.2])</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class ScoringServiceImpl implements ScoringService {

    private final GradeMapper gradeMapper;

    /**
     * Orchestre le recalcul complet d'un rapport.
     * L'ordre des opérations est critique pour la cohérence des agrégats.
     */
    @Override
    @Transactional
    public void calculerScoresComplets(Rapport rapport) {
        if (rapport == null || rapport.getEvaluations() == null) return;

        // ÉTAPE 1 : Mise à jour atomique des Constats
        // [R1.1] Score Constat = P x G
        // On s'assure que chaque ligne a son score unitaire à jour avant d'agréger.
        rapport.getEvaluations().stream()
                .flatMap(eval -> eval.getConstats().stream())
                .forEach(Constat::updateScore);

        // ÉTAPE 2 : Calcul des scores par Domaine
        // [R1.3] Agrégation par moyenne pondérée des constats mis à jour.
        rapport.getEvaluations().forEach(this::calculerScoreDomaine);

        // ÉTAPE 3 : Calcul Global Rapport
        // [R1.4] Moyenne arithmétique des scores de domaines valides.
        calculerScoreGlobal(rapport);
    }

    /**
     * Calcule la note d'un domaine spécifique selon les règles de gestion d'état [R1.3].
     * Gère les cas : N/A, RAS, Vierge et Calcul Standard.
     */
    public void calculerScoreDomaine(EvaluationDomaine eval) {
        // 1. Cas "N/A" (Non Applicable) [R1.3 - État N/A]
        // Exclusion stricte du calcul global. Le score est explicitement NULL.
        if (Boolean.TRUE.equals(eval.getIsNotApplicable())) {
            resetScoreDomaine(eval);
            return;
        }

        // 2. Cas "RAS" (Rien à Signaler) [R1.3 - État RAS]
        // Valeur forfaitaire de 1.0 (équivalent A) pour récompenser la conformité.
        if (Boolean.TRUE.equals(eval.getIsAucunConstatReleve())) {
            eval.setScoreMoyenPondere(new BigDecimal("1.0"));
            eval.setNoteLettre(NoteLettre.A); // [R2.1]
            eval.setScoreRadar(5);            // [R2.2] Projection A -> 5
            return;
        }

        // 3. Filtrage des constats ACTIFS
        List<Constat> constatsActifs = eval.getConstats().stream()
                // [R1.3 - Exclusion stricte] : On exclut les constats incomplets (P ou G manquants)
                .filter(c -> c.getProbabilite() != null && c.getGravite() != null)
                // [R1.2 - Soldé/Non-soldé] : On exclut les constats soldés du calcul (score neutralisé)
                .filter(c -> !Boolean.TRUE.equals(c.getEstSolde()))
                .toList();

        // 4. Cas "Vierge" (Ni RAS, ni N/A, ni constat actif) [R1.3 - État Vierge]
        // Pas de données suffisantes pour noter. Score NULL.
        if (constatsActifs.isEmpty()) {
            resetScoreDomaine(eval);
            return;
        }

        // 5. Calcul Standard (Moyenne Pondérée) [R1.3 - Formule]
        BigDecimal totalPondere = BigDecimal.ZERO;
        BigDecimal sommeCoeffs = BigDecimal.ZERO;

        for (Constat c : constatsActifs) {
            // Récupération du coefficient (défaut 1 si référentiel incomplet)
            int coeffInt = (c.getSousDomaine() != null) ? c.getSousDomaine().getCoefficientParDefaut() : 1;
            BigDecimal coeff = BigDecimal.valueOf(coeffInt);

            // c.getScoreConstat() est garanti à jour via l'étape 1
            BigDecimal scoreConstat = BigDecimal.valueOf(c.getScoreConstat());

            totalPondere = totalPondere.add(scoreConstat.multiply(coeff));
            sommeCoeffs = sommeCoeffs.add(coeff);
        }

        // Division protégée et conversion
        if (sommeCoeffs.compareTo(BigDecimal.ZERO) > 0) {
            // [R1.3 - Arrondi] BigDecimal avec RoundingMode.HALF_UP à 1 décimale
            BigDecimal moyenne = totalPondere.divide(sommeCoeffs, 1, RoundingMode.HALF_UP);
            eval.setScoreMoyenPondere(moyenne);

            // [R2.1] Conversion Score -> Lettre (ex: 12.0 -> C)
            NoteLettre lettre = gradeMapper.toLetter(moyenne);
            eval.setNoteLettre(lettre);

            // [R2.2] Projection Lettre -> Radar (ex: C -> 3)
            eval.setScoreRadar(gradeMapper.toRadarScore(lettre));
        } else {
            resetScoreDomaine(eval);
        }
    }

    /**
     * Calcule le score global du rapport [R1.4].
     * Moyenne arithmétique des scores de domaines non NULL.
     */
    public void calculerScoreGlobal(Rapport rapport) {
        List<BigDecimal> scoresDomaines = rapport.getEvaluations().stream()
                .map(EvaluationDomaine::getScoreMoyenPondere)
                // [R1.4] Exclusion des scores NULL (N/A ou Vierges)
                .filter(Objects::nonNull)
                .toList();

        if (scoresDomaines.isEmpty()) {
            rapport.setScoreGlobal(null);
            rapport.setNoteGenerale(null);
            return;
        }

        BigDecimal somme = scoresDomaines.stream().reduce(BigDecimal.ZERO, BigDecimal::add);

        // [R1.4] Moyenne simple des domaines applicables
        BigDecimal moyenneGlobale = somme.divide(
                BigDecimal.valueOf(scoresDomaines.size()),
                1,
                RoundingMode.HALF_UP
        );

        rapport.setScoreGlobal(moyenneGlobale);
        // [R2.1] La note générale suit le même barème que les domaines
        rapport.setNoteGenerale(gradeMapper.toLetter(moyenneGlobale));
    }

    /**
     * Réinitialise les scores d'un domaine (Cas Vierge ou N/A).
     */
    private void resetScoreDomaine(EvaluationDomaine eval) {
        eval.setScoreMoyenPondere(null);
        eval.setNoteLettre(null);
        // [R2.2] Aucune lettre : maintien de l'axe sur le radar avec projection à 0
        eval.setScoreRadar(0);
    }
}
