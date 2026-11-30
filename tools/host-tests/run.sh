#!/usr/bin/env bash
# Same source and test lists as run.ps1 (30 Nov 2026: run.sh had fallen behind by 14 sources and 26 suites).
# Compile ArogyaDoot's pure-Kotlin logic with the host tests and run every suite.
set -e
cd "$(dirname "$0")"
SRC=../../app/src/main/java/com/example/arfas
: "${JSON_JAR:?set JSON_JAR to an org.json jar}"
: "${COROUTINES_JAR:?set COROUTINES_JAR to kotlinx-coroutines-core-jvm jar}"
CP="$JSON_JAR:$COROUTINES_JAR"
FILES="LogStub.kt ShareStub.kt ContextStub.kt AiRequestStub.kt"
for f in ArogyaVisit ArogyaSources ArogyaCapture ArogyaDangerSigns ArogyaClinicalText ArogyaFinishVisit \
         ArogyaModelClient ArogyaCloudApi ArogyaRegistry ArogyaGuided ArogyaAiExtras ArogyaFormSpecs ArogyaVisitQueue \
         ArogyaFlags SseStreamParser GenericKbPhase14Engine GenericKbRetrievalPlan GenericKbCorpusProfile \
         GenericKbIdentifierLane GenericKbQueryPlan GenericKbAliasIndex GenericKbKeyFacts AnswerProof \
         KnowledgeSourcePresentation CoreHealthFacts KbReplyText ArogyaQuestionType ArogyaMarkdown ArogyaDoseCheck \
         ArogyaHindiTerms ArogyaGuideDb ArogyaLang ArogyaDemoScript MetaVisionMath ArogyaAddPerson ArogyaAnswerFormat \
         ArogyaOfficialSources ArogyaOfficialAnswer ArogyaOnlinePolicy ArogyaClinicalGrounding ArogyaEvidenceSafety \
         ArogyaDocRender ArogyaMcpImmPage ArogyaVoiceStock ArogyaChangeSummary ArogyaOrigin ArogyaSetupMatch \
         ArogyaGrowth ArogyaBudget ArogyaAnmTemplate ArogyaExtractSplit ArogyaVerifiedAnswers ArogyaGoldPin \
         ArogyaTableOcr ArogyaPhotoText ArogyaAiUsed ArogyaSetupPlan ArogyaDictationText ArogyaSpeechLang \
         AndroGenerationLoopGuard ArogyaQuestionNormalizer ArogyaNotFromGuide ArogyaXlsx ArogyaConcerns \
         ArogyaDoseTable KbCalculator GenericKbQuestionRewrite ArogyaSopHistory ArogyaSopExamples ArogyaKvCapacity \
         GenericKbRerankFocus ArogyaEvidenceDedupe SopNavCore SopOnDeviceRag SopRagAnswer SopRagDecision \
         SopRagLanguage SopRagPages SopRagPlan SopRagProvenance SopRagTokens SopRagConversation SopRagRetrieval \
         SopRagClarify SopRagSafety SopNotebook SopProblemAnswers ArogyaHybridPolicy ArogyaStreamStop GenericKbScriptMatch ArogyaPassagePick SopCiteSupport; do FILES="$FILES $SRC/$f.kt"; done
rm -rf out && mkdir out
for t in FormSpecsTest FinishVisitTest RegistryTest ApplyTest FormsTest SampleTest FlowTest CloudTest GuidedTest SaveTest SpeedTest Batch2Test Batch3Test Batch4Test Batch5Test Batch6Test ReviewTest RegisterTablesTest StockRegisterTest GuideLibraryTest MedScanTest DemoTourTest DictationTextTest SpeechLangTest AnswerFixesTest QuestionNormalizerTest NotFromGuideTest PipelineSimTest MergeScriptsTest XlsxImportTest MedStockTest AiTableTest CountDotsTest PracticeTest AddPersonTest AnswerFormatTest TierTest DocRenderTest LinkedSaveTest VoiceStockTest StockMapTest ChangeSummaryTest OriginTest RefillTest MonthlyTest FormsVerifyTest ScrubTest SetupMatchTest GrowthTest DayCheckTest BudgetTest AnmTemplateTest ExtractSplitTest GoldMatchTest GoldPinTest ProofBatchTest TableOcrTest HbncLinkTest FormFillTest AshaJourneyTest RealLifeTest SetupPlanTest ConcernsTest DoseTableTest FollowUpTest SopHistoryTest SopExamplesTest KvCapacityTest RerankFocusTest QuestionKindTest EvidenceDedupeTest LoopGuardLongTest PhotoNothingTest EchoQuestionTest AqTest AsTest AuTest AwTest BaTest BbTest AskSopV3Test McpAuditTest CorrelationTest SopHybridTest SopProblemTest CardSalvageTest StreamStopTest SopPrefetchTest HybridPolicyTest KnownPeopleScrubTest PersonAgeTest BloodGroupTest SpelledCountTest SopCiteSupportTest; do
  echo "== $t"
  kotlinc $FILES $t.kt -cp "$CP" -d out/$t 2>&1 | grep -E "error" || true
  kotlin -cp "out/$t:$CP" ${t}Kt
done
