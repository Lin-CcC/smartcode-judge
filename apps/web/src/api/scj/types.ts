export interface ScjCourse {
  id?: number;
  code: string;
  name: string;
  term?: string;
  teacherId?: number;
  description?: string;
  status?: string;
  /** 课程默认要求语言，逗号分隔；空为不限。活动可用自己的值覆盖。 */
  languages?: string;
}

export interface ScjClazz {
  id?: number;
  courseId?: number;
  name: string;
  joinCode?: string;
  status?: string;
}

export interface ScjClassMember {
  id?: number;
  classId?: number;
  userId?: number;
  memberRole?: string;
  status?: string;
}

export interface ScjProblemCase {
  id?: number;
  problemId?: number;
  inputData: string;
  expectedOutput: string;
  score?: number;
  sortNo?: number;
  sampleFlag?: string;
}

export interface ScjProblem {
  id?: number;
  courseId?: number;
  title: string;
  type?: string;
  difficulty?: number;
  statementMd?: string;
  inputSpec?: string;
  outputSpec?: string;
  optionsJson?: string;
  answerJson?: string;
  rubricJson?: string;
  languages?: string;
  /** 函数题模板，{{code}} 为学生代码插入点；为空表示普通编程题 */
  functionTemplate?: string;
  /** 函数题唯一可用语言 */
  functionLanguage?: string;
  timeLimitMs?: number;
  memoryLimitMb?: number;
  status?: string;
  ownerId?: number;
  cases?: ScjProblemCase[];
}

export interface ScjActivityProblem {
  id?: number;
  activityId?: number;
  problemId: number;
  score: number;
  sortNo?: number;
}

export interface ScjActivity {
  id?: number;
  courseId?: number;
  classId?: number;
  /** 多班发布：本题目集覆盖的全部教学班；列表与详情响应会回填。 */
  classIds?: number[];
  /** classIds 对应的班级名称，列表页直接展示。 */
  classNames?: string[];
  title: string;
  kind?: string;
  startAt?: string;
  endAt?: string;
  durationMin?: number;
  status?: string;
  settingsJson?: string;
  /** 本题目集要求语言；发布后由后端固化，非空时不再受课程默认影响。 */
  languages?: string;
  /** 学生端列表专用：服务端时钟算出的分区与题数，前端不自己判时间 */
  phase?: 'upcoming' | 'active' | 'closed';
  problemCount?: number;
  problems?: ScjActivityProblem[];
}

export interface ScjAttempt {
  id?: number;
  activityId?: number;
  userId?: number;
  startedAt?: string;
  submittedAt?: string;
  /** 服务端截止时间 = min(活动结束, 开始 + 考试时长)，服务端计时以它为准 */
  deadlineAt?: string;
  status?: string;
  score?: number;
}

export interface ScjSubmission {
  id?: number;
  attemptId?: number;
  activityId?: number;
  problemId?: number;
  userId?: number;
  language?: string;
  sourceCode?: string;
  status?: string;
  verdict?: string;
  score?: number;
  timeMs?: number;
  memoryKb?: number;
  compileOutput?: string;
  judgeAt?: string;
}

export interface ScjSubmissionCase {
  id?: number;
  submissionId?: number;
  caseId?: number;
  verdict?: string;
  timeMs?: number;
  memoryKb?: number;
  output?: string;
}

export interface ScjGrade {
  id?: number;
  activityId?: number;
  userId?: number;
  score?: number;
  detailJson?: string;
  published?: string;
}

export interface ScjGradeRow extends ScjGrade {
  nickName?: string;
  updateTime?: string;
}

export interface ScjProblemStat {
  problemId: number;
  title?: string;
  score?: number;
  submitCount: number;
  acceptCount: number;
  submitUsers: number;
  acceptUsers: number;
  passRate: number;
  avgScore?: number;
}

export interface ScjRankingItem {
  problemId: number;
  title?: string;
  score: number;
  maxScore?: number;
  verdict?: string;
  submissionId?: number;
}

export interface ScjRankingRow {
  rank: number;
  userId: number;
  nickName?: string;
  score: number;
  status?: string;
  startedAt?: string;
  submittedAt?: string;
  problems: ScjRankingItem[];
}

export interface ScjOverviewBucket {
  label: string;
  count: number;
}

export interface ScjActivityOverview {
  activityId: number;
  title: string;
  kind?: string;
  status?: string;
  startAt?: string;
  endAt?: string;
  durationMin?: number;
  classId?: number;
  className?: string;
  memberCount: number;
  problemCount: number;
  totalScore: number;
  startedCount: number;
  submittedCount: number;
  gradedCount: number;
  submissionCount: number;
  avgScore: number;
  maxScore: number;
  minScore: number;
  passRate: number;
  avgScoreRate: number;
  scoreBuckets: ScjOverviewBucket[];
  problems: ScjProblemStat[];
}

export interface ScjSubmissionRow {
  id: number;
  activityId: number;
  attemptId: number;
  problemId: number;
  problemTitle?: string;
  userId: number;
  nickName?: string;
  language: string;
  status: string;
  verdict?: string;
  score?: number;
  maxScore?: number;
  timeMs?: number;
  memoryKb?: number;
  createTime?: string;
  judgeAt?: string;
}

export interface ScjSubmissionCaseRow {
  caseId: number;
  sortNo?: number;
  verdict: string;
  timeMs?: number;
  memoryKb?: number;
  caseScore?: number;
  earnedScore?: number;
  outputExcerpt?: string;
}

export interface ScjSubmissionDetail extends ScjSubmissionRow {
  timeLimitMs?: number;
  memoryLimitMb?: number;
  sourceCode?: string;
  compileOutput?: string;
  cases: ScjSubmissionCaseRow[];
}

export interface ScjAnswer {
  id?: number;
  attemptId?: number;
  problemId?: number;
  payload?: string;
  wordCount?: number;
  score?: number;
  scoredBy?: number;
  scoredAt?: string;
  version?: number;
  savedAt?: string;
}

export interface ScjPaperItem {
  problemId: number;
  title?: string;
  type?: string;
  maxScore?: number;
  answeredCount: number;
  avgScore: number;
  difficulty: number;
  scoreRate: number;
  fullScoreCount: number;
  zeroScoreCount: number;
  discrimination: number;
  verdicts: Record<string, number>;
  options: Record<string, number>;
  suggestion?: string;
}

export interface ScjPaperAnalysis {
  activityId: number;
  title: string;
  kind?: string;
  totalScore: number;
  studentCount: number;
  avgScore: number;
  avgScoreRate: number;
  passRate: number;
  maxScore: number;
  minScore: number;
  items: ScjPaperItem[];
}

export interface ScjLlmReviewDecision {
  id?: number;
  llmReviewId?: number;
  reviewerId?: number;
  decision?: string;
  finalScore?: number;
  comment?: string;
}

export interface ScjLlmReview {
  id: number;
  activityId: number;
  problemId: number;
  userId: number;
  attemptId?: number;
  answerId?: number;
  nickName?: string;
  mode?: string;
  provider?: string;
  model?: string;
  status?: string;
  parsedJson?: string;
  confidence?: number;
  needsHumanReview?: number;
  latencyMs?: number;
  errorCode?: string;
  finishedAt?: string;
  decision?: ScjLlmReviewDecision;
}

export interface ScjExamRoom {
  id?: number;
  campus?: string;
  building: string;
  roomNo: string;
  capacity: number;
  equipment?: string;
  status?: string;
}

export interface ScjExamSession {
  id?: number;
  activityId: number;
  classId?: number;
  roomId: number;
  startAt: string;
  endAt: string;
  durationMin?: number;
  capacity?: number;
  status?: string;
  publishedAt?: string;
}

export interface ScjExamSeat {
  id?: number;
  sessionId: number;
  userId: number;
  seatNo: string;
  ticketNo: string;
  status?: string;
  checkedInAt?: string;
}

export interface ScjProctorRow {
  userId: number;
  nickName?: string;
  seatNo?: string;
  ticketNo?: string;
  checkedInAt?: string;
  online: boolean;
  answered: number;
  total: number;
  status: string;
  startedAt?: string;
  deadlineAt?: string;
  openIncidents: number;
  alerts: string[];
}

export interface ScjExamIncident {
  id: number;
  sessionId?: number;
  activityId: number;
  userId?: number;
  nickName?: string;
  type: string;
  level: string;
  detail?: string;
  status: string;
  createTime?: string;
}

export interface ScjProblemSolution {
  id: number;
  problemId: number;
  language: string;
  sourceCode: string;
  createTime?: string;
}

export interface ScjSelftestCase {
  caseId: number;
  sortNo: number;
  sampleFlag?: string;
  verdict?: string;
  timeMs?: number;
  memoryKb?: number;
  outputExcerpt?: string;
}

export interface ScjSelftestRun {
  id: number;
  problemId: number;
  actorRole: string;
  caseScope: string;
  language: string;
  status: string;
  verdict?: string;
  compileOutput?: string;
  failReason?: string;
  caseTotal?: number;
  createTime?: string;
  finishAt?: string;
  cases?: ScjSelftestCase[];
}
