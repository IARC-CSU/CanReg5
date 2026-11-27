# CanReg5 Probabilistic Record Linkage Specification: Fellegi–Sunter Engine

**Branch:** `feature/fellegi-sunter` (branched from `feature/java25`)  
**Status:** Architecture & Design Specification (Phase 1 Prototype Included)  
**Runtime Baseline:** Java 25 LTS (`commons-codec 1.17.1`, `jackson-databind 2.18.3`, `Apache Derby 10.17.1.0`)

---

## 1. Executive Overview & Motivation

CanReg5's existing person-search engine (`DefaultPersonSearch`, adapted from Andy Cooke's 2008 *DEPedits* algorithm) computes a fixed manual weighted average over selected patient variables, gated by optional single-pass conjunctive (`AND`) blocking. While effective for small-to-medium registries, it has structural limitations for high-volume cancer registries, passive pathology/FHIR e-reporting, and external mortality or screening linkages:

- **Manual fixed weights:** Registrars must hand-tune weights and thresholds without statistical grounding ($m$/$u$ probabilities are ignored; `disc_power`, `reliability`, and `prescence` XML elements exist but are unused).
- **No value-frequency awareness:** Agreement on a common surname (`SMITH`, `GARCIA`, `MOHAMMED`) scores the same as agreement on a rare surname.
- **Missing-value penalty:** Missing or `unknownCode` values contribute `0` to the numerator while staying in the maximum-score denominator, depressing scores for valid partial matches.
- **Fragile single-pass blocking:** Conjunctive SQL/Java blocking misses a true match whenever *any* blocked variable has a typo; meanwhile, unblocked global duplicate search iterates over all $O(N^2)$ pairs in Java.
- **English-centric & limited comparators:** Built-in `Soundex` is ASCII-only (and throws `NullPointerException` on non-Latin scripts), and no Jaro–Winkler, Damerau–Levenshtein, or European/international phonetic algorithms are wired in.

This specification introduces a full **Fellegi–Sunter (FS)** probabilistic record linkage engine inside CanReg5 while preserving 100% backward compatibility with existing `system.xml` configurations and `DefaultPersonSearch`.

```mermaid
flowchart LR
    DB["APP.PATIENT<br/>(Derby DB)"] -->|"Frequency Pass"| TF["TermFrequencyTable<br/>f(value) per variable"]
    DB -->|"Unblocked Random Sample"| USAMP["Random-Pair u-Sampler<br/>Empirical u_i(level)"]
    DB -->|"Disjunctive Multi-Pass Blocking"| BLK["MultiPassBlocker<br/>(OR Buckets + Packed Long Dedupe)"]
    BLK -->|"Candidate Pairs"| EM["FellegiSunterTrainer (EM)<br/>m_i(level), Prior lambda"]
    TF --> FS["FellegiSunterPersonSearch<br/>W(gamma) = Sum log2(m / u)"]
    USAMP --> FS
    EM --> FS
    FS -->|"P < T_low"| NON["Non-Match<br/>(Discarded)"]
    FS -->|"T_low <= P < T_high"| CLER["Clerical Review Queue<br/>(ComparePatientsInternalFrame)"]
    FS -->|"P >= T_high"| HIGH["High-Confidence Match<br/>(Prioritized Confirmation / Merge)"]
    CLER -->|"Registrar Decision"| STAT["PersonSearch Status<br/>(mpstatus.tsv)"]
    HIGH -->|"Registrar Decision"| STAT
```

| Dimension | Legacy `DefaultPersonSearch` | Proposed `FellegiSunterPersonSearch` |
| :--- | :--- | :--- |
| **Scoring Formula** | Normalized manual weighted sum $\in [0, 100]$ | Log-likelihood ratio sum $W(\gamma) = \sum_i \log_2 \frac{m_i(\gamma_i)}{u_i(\gamma_i)}$ converted to posterior $P(M \mid \gamma)$ |
| **Parameter Estimation** | Hand-tuned XML `<ns3:weigth>` and `<ns3:minimum_match>` | Unsupervised EM ($m$, $\lambda$) + random-pair sampling ($u$) + cold-start registry priors |
| **Name Frequency** | Unweighted | Term-frequency (TF) adjusted $u_i(v) = \max(f_i(v), 1/N)$ |
| **Missing Values** | Counted against max denominator (penalty) | Neutral weight $w_i(\text{missing}) = 0$ (likelihood ratio $= 1$) |
| **Blocking Strategy** | Single conjunctive `AND` block; $O(N^2)$ global loop | Multi-pass disjunctive `OR` blocking (`MultiPassBlocker`) with bucket cap guardrails |
| **Decision Thresholds** | Single `minimum_match` threshold | Dual thresholds: lower $T_{\text{low}}$ (clerical review) & upper $T_{\text{high}}$ (probable match) |
| **Interpretability** | Scalar percentage only | Per-field `MatchExplanation` breakdown (`+w_i` / `-w_i` per field) |

---

## 2. Mathematical Model

### 2.1 Comparison Vector ($\gamma$)
For each candidate patient pair $(a, b)$ and each configured comparison variable $i \in \{1, \dots, k\}$, a field comparator produces a discrete comparison level $\gamma_i \in \mathcal{L}_i$ plus an optional exact agreement value key for term-frequency lookup:

| Variable Category | Discrete Comparison Levels ($\mathcal{L}_i$) |
| :--- | :--- |
| **Names / Free Text** | `EXACT` ($\text{JW} = 1.0$), `HIGH_PARTIAL` ($\text{JW} \ge 0.92$ or phonetic match), `LOW_PARTIAL` ($\text{JW} \ge 0.80$), `DISAGREE`, `MISSING` |
| **Dates (`YYYYMMDD`)** | `EXACT` (full date), `TRANSPOSED_DM` (day/month swap or reversed digits), `PARTIAL_YM` (year + month match, day missing/`00`/`99`, or within `±yearRange`), `YEAR_ONLY` (year exact only), `DISAGREE`, `MISSING` |
| **Codes / IDs / Sex** | `EXACT`, `PARTIAL` (prefix match $\ge 0.70$, optional for hierarchical codes), `DISAGREE`, `MISSING` |
| **Numbers (e.g. Age)** | `EXACT`, `NEAR` (relative difference $\le 5\%$), `CLOSE` (relative difference $\le 25\%$), `DISAGREE`, `MISSING` |

Missing values (`null`, empty/whitespace, or matching the variable's configured `unknownCode`) map to `MISSING`.

### 2.2 Log-Likelihood Ratio & Posterior Probability
Under the Fellegi–Sunter conditional independence assumption across comparison fields:

$$m_i(\ell) = P(\gamma_i = \ell \mid M), \qquad u_i(\ell) = P(\gamma_i = \ell \mid U)$$

where $M$ is the class of true matches and $U$ is the class of true non-matches. The per-field Bayes factor weight (in bits) at level $\ell$ is:

$$w_i(\ell) = \begin{cases} 0, & \text{if } \ell = \text{MISSING} \\[4pt] \log_2 \dfrac{m_i(\ell)}{u_i(\ell)}, & \text{otherwise} \end{cases}$$

The composite pair weight and Bayes posterior match probability are:

$$W(\gamma) = \sum_{i=1}^{k} w_i(\gamma_i), \qquad P(M \mid \gamma) = \frac{\lambda \cdot 2^{W(\gamma)}}{\lambda \cdot 2^{W(\gamma)} + (1 - \lambda)}$$

where $\lambda = P(M)$ is the prior probability that a random pair in the comparison space is a match.

- **API compatibility:** `PersonSearcher.compare(...)` and `compareDataOnly(...)` return `float` values in `[0, 100]` equal to $100 \times P(M \mid \gamma)$, allowing seamless display in `PersonSearchFrame` and `PersonSearchListener` while raw log-odds $W(\gamma)$ and per-field $w_i(\gamma_i)$ are exposed via `MatchExplanation`.
- **Clerical review & dual thresholds:**
  - $P(M \mid \gamma) < T_{\text{low}}$: definite non-match (excluded from results).
  - $T_{\text{low}} \le P(M \mid \gamma) < T_{\text{high}}$: ambiguous clerical review zone (requires registrar inspection).
  - $P(M \mid \gamma) \ge T_{\text{high}}$: high-confidence probable match (surfaced first in `ComparePatientsInternalFrame`; still confirmed by a human registrar in accordance with IARC registry governance).

### 2.3 Value-Specific Term-Frequency (TF) Adjustment
When `use_term_frequency` is enabled for a variable (such as `FamN`, `FirstN`, or `BirthD`), `TermFrequencyTable` performs one fast streaming scan over `APP.PATIENT` to count normalized non-missing values:

$$f_i(v) = \max\!\left(\frac{\text{count}_i(v)}{N_i},\; \frac{1}{N_i}\right)$$

When pair $(a, b)$ agrees at level `EXACT` on shared normalized value $v$, $u_i(\text{EXACT})$ is replaced with $u_i(v) = \text{clamp}(f_i(v), \epsilon, 1 - \epsilon)$ (re-weighted consistently when errors are modeled). Agreeing on a rare value yields a substantially higher $+w_i$ than agreeing on a highly common value.

---

## 3. Unsupervised Parameter Estimation (EM) & Cold Start

`FellegiSunterTrainer` estimates $(u, m, \lambda)$ without requiring labeled training pairs, while optionally leveraging existing confirmed duplicates (`mpstatus.tsv`: `2 Done: Mult. Prim.` / `3 Done: Duplicate`) when present:

```mermaid
flowchart TD
    PAT["APP.PATIENT Snapshot<br/>(Selected Linkage Columns)"] --> UEST["1. Unblocked Random-Pair Sampler<br/>Sample S pairs (e.g. 100,000)<br/>-> Estimate u_i(level) per field"]
    PAT --> BLKP["2. Multi-Pass Candidate Generator<br/>Pass p = 1..B blocking passes"]
    BLKP --> EM["3. Blocked EM Loop (Multi-Block De-biased)<br/>E-step: g_j = P(M | gamma_j)<br/>M-step: update m_i(level) on passes NOT blocking on i,<br/>update prior lambda"]
    UEST --> EM
    STAT["Confirmed Pairs (Optional)<br/>(PersonSearch in {2, 3})"] -.->|"Anchor / Warm-Start"| EM
    EM -->|"Converged (|delta lambda| < 1e-5) & pairs >= minSample"| MODEL["Trained FellegiSunterModel<br/>(.json / system.xml)"]
    PAT -->|"Too few pairs (< 50)"| COLD["Cold-Start Registry Priors<br/>Default m_exact ~ 0.90-0.98"]
    COLD --> MODEL
```

1. **Unblocked $u$-Estimation:** Draw $S$ random pairs (default $\min(100{,}000, \binom{N}{2})$) uniformly without blocking; since true matches constitute $\ll 1\%$ of random pairs, empirical level frequencies estimate $u_i(\ell)$ without blocking distortion. Smooth unseen levels with Laplace smoothing ($+1$).
2. **Multi-Block De-Biased EM:** Running EM inside a single block (e.g., on `BirthYear` + `Sex`) pins `Sex` and `BirthYear` to artificial agreement across all candidate pairs. Following the *Splink* multi-block training strategy, for each blocking pass $b$:
   - Run E-step across all passes' candidate pairs:
     $$g_j^{(t)} = \frac{\lambda^{(t)} \prod_i m_i^{(t)}(\gamma_{j,i})}{\lambda^{(t)} \prod_i m_i^{(t)}(\gamma_{j,i}) + (1 - \lambda^{(t)}) \prod_i u_i(\gamma_{j,i})}$$
   - Update $m_i^{(t+1)}(\ell)$ **only using pairs from blocking passes that do not condition on variable $i$**, guaranteeing $m_i(\text{DISAGREE})$ and $m_i(\text{EXACT})$ remain identifiable.
   - Clamp all probabilities to $[\epsilon, 1 - \epsilon]$ ($\epsilon = 10^{-4}$) to prevent numeric underflow or infinite weights.
3. **Cold-Start Fallback:** For newly created or very small registries ($N < 50$ or negligible estimated duplicates), fall back to curated cancer-registry defaults ($m_{\text{exact}}$ `0.90–0.98`, $m_{\text{partial}}$ `0.02–0.08`, $m_{\text{disagree}}$ `0.01–0.05`) until enough cases accumulate.

---

## 4. Field Comparators & International Name Support

All new comparators live in `canreg.common.qualitycontrol.linkage.StringComparators` (Phase 1), using only the JDK 25 standard library and already-bundled `commons-codec-1.17.1.jar`:

- **Unicode Normalization (`StringComparators.normalize`):** Trims input, decomposes Unicode (`Normalizer.Form.NFD`), strips combining diacritics (`\p{InCombiningDiacriticalMarks}+`), and uppercases with `Locale.ROOT` so `José` $\equiv$ `JOSE` and `Müller` $\equiv$ `MULLER`.
- **Jaro–Winkler (`jaroWinklerSimilarity` / `jaroWinklerPercent`):** Standard prefix scale $p = 0.1$ up to $l = 4$ applied when Jaro similarity $\ge 0.70$. Outperforms substring heuristics for short names, OCR typos, and transpositions (`MARTHA` vs `MARHTA`).
- **Damerau–Levenshtein (`damerauLevenshteinDistance` / `damerauLevenshteinPercent`):** Optimal string alignment distance treating adjacent character swaps (`1984` $\leftrightarrow$ `1948`, `SMTIH` $\leftrightarrow$ `SMITH`) as edit distance `1`.
- **International Phonetics (`commons-codec`):**
  - `double_metaphone` (`org.apache.commons.codec.language.DoubleMetaphone`, max length 4): Compares both primary and alternate phonetic encodings (`SCHMIDT` / `SMITH`, Slavic/Romance variants).
  - `cologne_phonetic` (`org.apache.commons.codec.language.ColognePhonetic`): Tuned for German/Central European surnames (`MÜLLER` / `MEIER` / `MAYER`).
  - **Non-Latin safety:** Returns `false` (`0` similarity) gracefully instead of throwing `NullPointerException` when phonetic encoders yield `null` or empty keys (also fixing the NPE in legacy `Soundex` comparison).
- **Safe `compareText` (`alpha`):** Fixes the legacy `String.replaceAll(sub, ...)` regex bug by replacing substrings literally (`String.replace`), avoiding crashes on names containing `(`, `)`, `[`, `.`, or `*`.
- **Planned Phase 2 Cross-Field & Date Enhancements:** Combined `FirstN` $\leftrightarrow$ `FamN` swap evaluation (detecting hospital feeds that invert given/family names) and discrete `YYYYMMDD` comparison levels handling `00`/`99` unknown day/month and day/month swaps.

---

## 5. Multi-Pass Disjunctive Blocking

Current global search (`CanRegServerImpl.nextStepGlobalPersonSearch`) visits all $\binom{N}{2}$ pairs in Java, while single-patient search (`CanRegServerImpl.performPersonSearch`) applies only one conjunctive `AND` SQL filter—so one typo in a blocked field causes false negatives.

```mermaid
flowchart LR
    REC["APP.PATIENT Records"] --> P1["Pass 1 Block Key<br/>Sex | BirthYear ±1 | DoubleMetaphone(FamN)"]
    REC --> P2["Pass 2 Block Key<br/>BirthDate | Prefix3(FirstN)"]
    REC --> P3["Pass 3 Block Key<br/>Exact(NationalID)"]
    P1 -->|"Skip buckets > maxBucketSize"| CAN["Union & Pair Deduplication<br/>LongHashSet((minId << 32) | maxId)"]
    P2 -->|"Skip buckets > maxBucketSize"| CAN
    P3 -->|"Skip buckets > maxBucketSize"| CAN
    CAN --> SCORE["Candidate Pair Scoring<br/>FellegiSunter / DefaultPersonSearch"]
```

- **`BlockingRule` & `MultiPassBlocker` (Phase 1):** Supports ordered blocking passes composed of one or more `KeySpec` transforms (`EXACT`, `YEAR` with `±yearRange`, `PREFIX_3`, `SOUNDEX`, `DOUBLE_METAPHONE`, `COLOGNE_PHONETIC`). Missing or unknown values never enter a pass's bucket; multi-value transforms (`YEAR` range, `DOUBLE_METAPHONE` primary + alternate) emit all valid composite keys.
- **Degenerate bucket protection:** `maxBucketSize` (configurable; default `5000` for multi-pass FS rules, `0` = unlimited for legacy single-variable blocks like `Sex`-only so legacy recall is preserved 100%) prevents pathological buckets on corrupt values (e.g., `19000101`) from degrading into $O(N^2)$ scans.
- **Single-patient SQL pushdown:** `CanRegServerImpl.performPersonSearch` skips SQL exact-equality pushdown for all phonetic algorithms (`CompareAlgorithms.isPhonetic()`), and in Phase 2 will combine disjunctive passes into a `UNION` query on `APP.PATIENT` (falling back to in-memory multi-pass evaluation when a pass relies purely on phonetic keys).

---

## 6. Backward-Compatible Schema (`system.xml`) & Model Persistence

Existing `system.xml` files continue to parse without change under `Tools.getPersonSearchVariables` and `src/META-INF/canregSystemFileSchema.xsd`. Proposed optional extensions under `<ns3:search_variables>`:

```xml
<ns3:search_variables>
  <ns3:linkage_method>fellegi_sunter</ns3:linkage_method> <!-- legacy (default) | fellegi_sunter -->
  <ns3:prior_lambda>0.002</ns3:prior_lambda>
  <ns3:lower_threshold>55.0</ns3:lower_threshold>
  <ns3:upper_threshold>85.0</ns3:upper_threshold>
  <ns3:minimum_match>70</ns3:minimum_match> <!-- preserved for backward compatibility -->

  <ns3:blocking_rules>
    <ns3:blocking_rule name="PhoneticSurname_BirthYear_Sex" max_bucket_size="5000">
      <ns3:key variable="FamN" transform="DOUBLE_METAPHONE" />
      <ns3:key variable="BirthD" transform="YEAR" year_range="1" />
      <ns3:key variable="Sex" transform="EXACT" />
    </ns3:blocking_rule>
    <ns3:blocking_rule name="ExactBirthDate_FirstPrefix" max_bucket_size="5000">
      <ns3:key variable="BirthD" transform="EXACT" />
      <ns3:key variable="FirstN" transform="PREFIX_3" />
    </ns3:blocking_rule>
  </ns3:blocking_rules>

  <ns3:search_variable>
    <ns3:variable_name>FamN</ns3:variable_name>
    <ns3:weigth>25</ns3:weigth>
    <ns3:compare_algorithm>jaro_winkler</ns3:compare_algorithm>
    <ns3:use_term_frequency>true</ns3:use_term_frequency>
    <ns3:m_probabilities exact="0.91" high_partial="0.05" low_partial="0.02" disagree="0.02" />
    <ns3:u_probabilities exact="0.004" high_partial="0.008" low_partial="0.025" disagree="0.963" />
  </ns3:search_variable>
</ns3:search_variables>
```

Large learned **term-frequency histograms** and training diagnostics (iteration history, convergence delta, pair counts) will be persisted via Jackson (`2.18.3`) in a sidecar JSON file (e.g., `<dbDir>/person-search-model.json`) rather than bloating `system.xml`.

---

## 7. Phased Implementation Roadmap & Verification Strategy

### Phase 1: Foundation, Comparators & Multi-Pass Blocking *(Current Prototype)*
- **Scope:**
  - Promote `getPatientVariables`, `compareDataOnly`, `explain`, and `getBlockingRules` onto `PersonSearcher` interface; eliminate `DefaultPersonSearch` downcasts in `CanRegServerImpl`.
  - Add `canreg.common.qualitycontrol.linkage` package: `StringComparators` (Jaro–Winkler, Damerau–Levenshtein, Double Metaphone, Cologne Phonetic, Unicode NFD normalization, safe Soundex), `BlockingRule`, `MultiPassBlocker`, and `MatchExplanation`.
  - Wire new algorithms into `PersonSearcher.CompareAlgorithms`, `DefaultPersonSearch`, and `CanRegServerImpl` (`isPhonetic()` check and blocked adjacency list in `nextStepGlobalPersonSearch`).
  - Fix legacy regex metacharacter crash in `compareText` and `Soundex` non-Latin `NullPointerException`.
- **Verification:** `StringComparatorsTest`, `MultiPassBlockerTest`, extended `DefaultPersonSearchTest`, and full `ant test` suite passing with zero regressions.

### Phase 2: Fellegi–Sunter Scorer, EM Trainer & Term Frequency
- **Scope:**
  - Implement `ComparisonLevel`, `FellegiSunterVariableConfig`, `TermFrequencyTable`, `FellegiSunterPersonSearch`, and `FellegiSunterTrainer` (random-pair $u$-sampler + multi-block EM + cold-start priors + name-swap comparator).
  - Update `canregSystemFileSchema.xsd`, `Tools.java`, and a Jackson-based `LinkageModelStore` for `.json` model/TF persistence.
- **Verification:** Synthetic cancer-registry benchmark generator (typos, OCR errors, missing fields, date/name swaps, twins) validating EM parameter recovery, precision/recall, F1, and speedups vs. legacy `DefaultPersonSearch`.

### Phase 3: Server RMI Endpoints & Swing UI Integration
- **Scope:**
  - Add supervisor-gated `trainPersonSearchModel(...)` and explanation lookup methods to `CanRegServerInterface`, `CanRegServerProxy`, `CanRegRegistryProxy`, and `CanRegServerImpl`, plus `UNION` SQL blocking for single-patient search in `CanRegDAO`.
  - Update `PersonSearchVariablesPanel`, `PersonSearchVariablePanel`, `PersonSearchFrame`, and `ComparePatientsInternalFrame` (both `.java` and NetBeans `.form` files) with mode selection, blocking-rule builder, **"Estimate Parameters (EM)"** wizard, dual thresholds, and per-field log-likelihood breakdown display.
- **Verification:** End-to-end Derby client-server JUnit tests + manual GUI verification on macOS and Windows.
