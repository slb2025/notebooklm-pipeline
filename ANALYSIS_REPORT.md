# Rapport d'Analyse : PoC Expertise Navale

Ce document synthétise l'analyse statique du code Java et du schéma SQL fournis, en se concentrant sur la cohérence des règles métier (Hooks JPA) et la performance (N+1, Lazy Loading).

## 1. Analyse de la Cohérence (Logique & Hooks JPA)

### 1.1. Désynchronisation des Agrégats (Risque Critique)
**Problème :**
L'entité `Constat` dispose d'un Hook `@PrePersist/@PreUpdate` (`updateScore()`) qui calcule `scoreConstat = P * G`.
Cependant, les entités parentes `EvaluationDomaine` et `Rapport` ne disposent d'aucun mécanisme automatique (Listener ou Hook) pour recalculer leurs propres agrégats (moyennes, scores globaux) lorsqu'un constat est modifié.
La logique d'agrégation réside exclusivement dans le `ScoringServiceImpl`.

**Scénario de Défaillance :**
Si un développeur sauvegarde un `Constat` via un `ConstatRepository` (ou via cascade depuis `EvaluationDomaine`) **sans appeler explicitement** `ScoringService.calculerScoresComplets(rapport)`, alors :
1.  Le `Constat` sera à jour en BDD (score correct).
2.  L'`EvaluationDomaine` (score moyen) et le `Rapport` (score global) contiendront des **données obsolètes** (stale data).

**Recommandation :**
*   **Option 1 (Robuste) :** Supprimer les setters publics sur les champs de score et obliger le passage par le Service pour toute modification impactant le score.
*   **Option 2 (JPA Event Listener) :** Implémenter un `EntityListener` sur `Constat` qui déclenche une invalidation ou un recalcul asynchrone du parent, bien que cela soit complexe à gérer dans une transaction.
*   **Validation :** Ajouter un test unitaire qui vérifie que modifier un constat sans passer par le service laisse le rapport dans un état incohérent, pour prouver le risque.

### 1.2. Redondance de Logique
**Observation :**
La méthode `Constat.updateScore()` est appelée deux fois lors d'un cycle complet :
1.  Explicitement par `ScoringServiceImpl` (Étape 1).
2.  Automatiquement par Hibernate via `@PreUpdate` au moment du flush.

**Impact :** Faible impact performance, mais confusion sur la "source de vérité". Le Hook est une sécurité (Défense en profondeur), le Service est l'orchestrateur.

### 1.3. Immuabilité Non Garantie [R4.2]
**Problème :**
Le commentaire `[R4.2]` indique que le statut `ENREGISTRE_VERROUILLE` doit empêcher les modifications.
Aucune contrainte technique dans le code des entités (`@PreUpdate`) n'empêche de modifier un rapport verrouillé via setters + save.

**Recommandation :**
Ajouter un contrôle de sécurité dans un `@PreUpdate` sur `Rapport` (et ses enfants via propagation) :
```java
@PreUpdate
protected void onUpdate() {
    if (this.statut == RapportStatut.ENREGISTRE_VERROUILLE) {
        throw new IllegalStateException("Modification interdite sur un rapport verrouillé.");
    }
}
```

---

## 2. Analyse de la Performance (N+1 & Lazy Loading)

### 2.1. Problème N+1 dans `ScoringService` (Critique)
**Code concerné :** `ScoringServiceImpl.calculerScoreDomaine`
**Analyse :**
```java
// Dans la boucle for (Constat c : constatsActifs)
int coeffInt = (c.getSousDomaine() != null) ? c.getSousDomaine().getCoefficientParDefaut() : 1;
```
L'accès à `c.getSousDomaine()` déclenche une requête SQL (`SELECT * FROM sous_domaine WHERE id = ?`) pour **chaque constat**, car la relation est `@ManyToOne(fetch = FetchType.LAZY)`.

**Impact :**
Pour un rapport avec 8 domaines et 10 constats par domaine :
*   1 Requête Rapport
*   1 Requête Evaluations (SubSelect)
*   8 Requêtes Collections de Constats (Lazy loading standard)
*   **80 Requêtes** unitaires pour `SousDomaine` (pire cas sans cache 2nd niveau).

**Solution :**
Utiliser un chargement joint (`JOIN FETCH`) pour récupérer les constats **ET** leurs sous-domaines en une seule fois, ou utiliser un `BatchSize`.

### 2.2. Problème N+1 dans `calculerScoresComplets`
**Analyse :**
La méthode parcourt tout le graphe d'objets : `rapport -> evaluations -> constats`.
Si le rapport a été chargé via `RapportRepository.findById` (standard), les collections `evaluations` et `constats` sont Lazy.
L'appel au service déclenchera une cascade de requêtes (Lazy Loading) séquentielle.

### 2.3. Repository `findAllSummaries`
**Code concerné :** `RapportRepository.findAllSummaries`
**Analyse :**
L'`@EntityGraph` est correctement configuré pour charger le contexte (Navire, Site, Client, Expert).
Cependant, il ne charge **pas** les `evaluations`.
Si cette liste est utilisée pour afficher un tableau de bord avec le "Score Global", c'est parfait (le score est dans `Rapport`).
Si elle est utilisée pour exporter un Excel détaillé, cela déclenchera le problème N+1 massif décrit plus haut pour chaque ligne.

---

## 3. Analyse du Schéma & Mapping

### 3.1. Cohérence des Types
*   **`score_global`** : `BigDecimal(19,2)` (Java) vs `DECIMAL(19,2)` (SQL). **OK**.
*   **Enums** : Les contraintes `CHECK` en SQL correspondent bien aux `EnumType.STRING`. **OK**.

### 3.2. Index Manquants
Le fichier `schema.sql` définit les Clés Étrangères (FK) mais ne crée pas d'index explicites sur ces colonnes (sauf si le SGBD le fait implicitement, ce qui n'est pas le cas de PostgreSQL par exemple).
**Risque :** Les jointures (ex: récupérer tous les rapports d'un navire) seront lentes (`Seq Scan`).
**Recommandation :** Ajouter `CREATE INDEX idx_rapport_navire ON rapport(navire_id);` etc.

### 3.3. Erreur Copier-Coller
**Fichier :** `DomaineRepository.java`
**Erreur :** Contient le code de `RapportRepository`. Il manque probablement la définition réelle de l'interface pour `Domaine`.

---

## 4. Synthèse et Priorités

| Priorité | Catégorie | Description | Action Recommandée |
| :--- | :--- | :--- | :--- |
| **P1** | **Performance** | N+1 Selects sur `SousDomaine` dans le calcul de score. | Refondre le chargement des données (EntityGraph complet ou Query spécifique avec JOIN FETCH). |
| **P1** | **Intégrité** | Risque de désynchronisation des scores agrégés. | Encapusler la modification des constats via le Service uniquement. |
| **P2** | **Sécurité** | Règle d'immuabilité [R4.2] non appliquée techniquement. | Ajouter un contrôle `@PreUpdate` bloquant sur l'entité. |
| **P3** | **SQL** | Index manquants sur les FK. | Ajouter les index dans `schema.sql`. |
