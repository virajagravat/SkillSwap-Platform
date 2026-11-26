import { useCallback, useEffect, useState } from 'react';
import {
  Award,
  CalendarClock,
  Check,
  ChevronLeft,
  ChevronRight,
  EyeOff,
  LoaderCircle,
  MessageSquareText,
  RefreshCw,
  Save,
  Sparkles,
  Star,
} from 'lucide-react';
import Avatar from '../components/ui/Avatar';
import Badge from '../components/ui/Badge';
import Button from '../components/ui/Button';
import Card from '../components/ui/Card';
import { useAuth } from '../contexts/AuthContext';
import { useToast } from '../contexts/ToastContext';
import { getFullPhotoUrl, getProfileByUserId } from '../services/profileApi';
import { getRequestServiceSkills } from '../services/skillSwapRequestApi';
import {
  getMyPendingReviews,
  getPublicUserReviews,
  getUserRating,
  submitReview,
  updateReviewDraft,
} from '../services/reviewApi';

const MAX_FEEDBACK_LENGTH = 1000;
const HTML_TAG_REGEX = /<\s*\/?\s*[a-zA-Z][^>]*>/;

const formatDateTime = (iso) => {
  if (!iso) return '—';
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return iso;
  return d.toLocaleString(undefined, {
    month: 'short',
    day: 'numeric',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  });
};

const formatTimeLeft = (deadlineIso) => {
  if (!deadlineIso) return '';
  const diffMs = new Date(deadlineIso).getTime() - Date.now();
  if (Number.isNaN(diffMs)) return '';
  if (diffMs <= 0) return 'Deadline passed';
  const totalHours = Math.floor(diffMs / (1000 * 60 * 60));
  const days = Math.floor(totalHours / 24);
  const hours = totalHours % 24;
  if (days > 0) return `${days}d ${hours}h left`;
  const mins = Math.max(1, Math.floor(diffMs / (1000 * 60)));
  return hours > 0 ? `${hours}h left` : `${mins}m left`;
};

const StarRatingInput = ({ value, onChange, size = 'md', label }) => {
  const [hovered, setHovered] = useState(0);
  const active = hovered || value || 0;
  const iconClass = size === 'sm' ? 'h-4 w-4' : 'h-6 w-6';

  return (
    <div className="inline-flex items-center gap-1" role="group" aria-label={label}>
      {[1, 2, 3, 4, 5].map((star) => {
        const filled = star <= active;
        return (
          <button
            key={star}
            type="button"
            onMouseEnter={() => setHovered(star)}
            onMouseLeave={() => setHovered(0)}
            onClick={() => onChange(star)}
            aria-label={`${star} star${star > 1 ? 's' : ''}`}
            className="rounded-md p-0.5 transition-transform hover:scale-110 focus:outline-none focus:ring-2 focus:ring-terracotta-400"
          >
            <Star
              className={`${iconClass} transition-colors ${
                filled
                  ? 'fill-amber-400 text-amber-400'
                  : 'text-slate-300 dark:text-slate-600'
              }`}
            />
          </button>
        );
      })}
    </div>
  );
};

const StarRatingDisplay = ({ value }) => (
  <span className="inline-flex items-center gap-0.5" aria-label={`Rated ${value} out of 5`}>
    {[1, 2, 3, 4, 5].map((star) => (
      <Star
        key={star}
        className={`h-4 w-4 ${
          star <= Math.round(value || 0)
            ? 'fill-amber-400 text-amber-400'
            : 'text-slate-300 dark:text-slate-600'
        }`}
      />
    ))}
  </span>
);

const PendingReviewCard = ({
  review,
  person,
  skillsMap,
  draft,
  busyKey,
  onChangeDraft,
  onSaveDraft,
  onSubmit,
}) => {
  const eligibleSkills = Array.isArray(review.eligibleSkillIds) ? review.eligibleSkillIds : [];
  const feedbackText = draft.feedback ?? '';
  const hasHtml = HTML_TAG_REGEX.test(feedbackText);
  const isBusy = busyKey === `save-${review.reviewId}` || busyKey === `submit-${review.reviewId}`;

  return (
    <Card className="p-5 sm:p-6">
      <div className="flex flex-col gap-5 sm:flex-row sm:items-start">
        <Avatar
          src={getFullPhotoUrl(person?.profilePhoto)}
          name={person?.name || `User #${review.revieweeId}`}
          size="lg"
        />

        <div className="min-w-0 flex-1 space-y-4">
          <div className="flex flex-wrap items-start justify-between gap-3">
            <div>
              <p className="text-xs font-medium uppercase tracking-wide text-slate-500 dark:text-slate-400">
                Review for
              </p>
              <h2 className="mt-0.5 text-lg font-serif font-semibold text-slate-900 dark:text-slate-100">
                {person?.name || `User #${review.revieweeId}`}
              </h2>
            </div>

            <div className="flex flex-wrap items-center gap-2">
              <Badge variant="amber" dot>
                {formatTimeLeft(review.deadlineAt) || 'Pending'}
              </Badge>
              <span className="inline-flex items-center gap-1.5 text-xs text-slate-500 dark:text-slate-400">
                <CalendarClock className="h-3.5 w-3.5 text-terracotta-500" />
                Due {formatDateTime(review.deadlineAt)}
              </span>
            </div>
          </div>

          {/* Blind review notice */}
          <div className="flex items-start gap-2.5 rounded-xl bg-terracotta-500/5 border border-terracotta-500/15 px-3.5 py-2.5 text-xs text-slate-600 dark:text-slate-300">
            <EyeOff className="h-4 w-4 text-terracotta-500 shrink-0 mt-0.5" />
            <span>
              Blind review: Your feedback stays private until your partner submits theirs or the 5-day deadline passes.
            </span>
          </div>

          {/* Overall Rating */}
          <div className="space-y-1.5">
            <div className="flex items-center justify-between">
              <label className="text-sm font-semibold text-slate-800 dark:text-slate-200">
                Overall Experience <span className="text-terracotta-600 dark:text-terracotta-400">*</span>
              </label>
              {draft.overallRating ? (
                <span className="text-xs font-semibold text-amber-600 dark:text-amber-400">
                  {draft.overallRating} / 5
                </span>
              ) : (
                <span className="text-xs text-slate-400">Select 1–5 stars</span>
              )}
            </div>
            <StarRatingInput
              value={draft.overallRating || 0}
              onChange={(val) => onChangeDraft(review.reviewId, { overallRating: val })}
              label="Overall rating"
            />
          </div>

          {/* Eligible Skill Ratings */}
          {eligibleSkills.length > 0 && (
            <div className="space-y-2 rounded-xl bg-slate-50 p-3.5 dark:bg-slate-800/60 border border-slate-200/70 dark:border-slate-700/60">
              <p className="text-xs font-semibold uppercase tracking-wide text-slate-500 dark:text-slate-400">
                Skill Taught (Optional)
              </p>
              <div className="space-y-2">
                {eligibleSkills.map((skillId) => {
                  const currentSkillRating = draft.skillRatings?.[skillId] || 0;
                  return (
                    <div key={skillId} className="flex flex-wrap items-center justify-between gap-2">
                      <span className="text-sm font-medium text-slate-700 dark:text-slate-200">
                        {skillsMap[String(skillId)] || `Skill #${skillId}`}
                      </span>
                      <div className="flex items-center gap-2">
                        <StarRatingInput
                          size="sm"
                          value={currentSkillRating}
                          onChange={(val) =>
                            onChangeDraft(review.reviewId, {
                              skillRatings: { ...(draft.skillRatings || {}), [skillId]: val },
                            })
                          }
                          label={`Rating for ${skillsMap[String(skillId)] || `Skill ${skillId}`}`}
                        />
                        {currentSkillRating > 0 && (
                          <button
                            type="button"
                            onClick={() => {
                              const nextSkills = { ...(draft.skillRatings || {}) };
                              delete nextSkills[skillId];
                              onChangeDraft(review.reviewId, { skillRatings: nextSkills });
                            }}
                            className="text-xs text-slate-400 hover:text-slate-600 dark:hover:text-slate-200"
                          >
                            Clear
                          </button>
                        )}
                      </div>
                    </div>
                  );
                })}
              </div>
            </div>
          )}

          {/* Feedback textarea */}
          <div className="space-y-1.5">
            <div className="flex items-center justify-between">
              <label className="text-sm font-semibold text-slate-800 dark:text-slate-200">
                Written Feedback <span className="text-xs font-normal text-slate-400">(Optional)</span>
              </label>
              <span
                className={`text-xs ${
                  feedbackText.length > MAX_FEEDBACK_LENGTH
                    ? 'text-rose-600 font-semibold'
                    : 'text-slate-400'
                }`}
              >
                {feedbackText.length} / {MAX_FEEDBACK_LENGTH}
              </span>
            </div>
            <textarea
              rows={3}
              maxLength={MAX_FEEDBACK_LENGTH}
              value={feedbackText}
              onChange={(e) => onChangeDraft(review.reviewId, { feedback: e.target.value })}
              placeholder="Share what went well during your skill exchange (plain text only)..."
              className="w-full rounded-xl border border-slate-200 bg-white px-3.5 py-2.5 text-sm text-slate-900 placeholder:text-slate-400 focus:border-terracotta-500 focus:outline-none focus:ring-2 focus:ring-terracotta-500/20 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-100"
            />
            {hasHtml && (
              <p className="text-xs text-rose-600 dark:text-rose-400">
                Plain text only — HTML tags are not allowed.
              </p>
            )}
          </div>

          {/* Actions */}
          <div className="flex flex-wrap items-center justify-end gap-2.5 pt-1">
            <Button
              size="sm"
              variant="secondary"
              leftIcon={<Save className="h-4 w-4" />}
              isLoading={busyKey === `save-${review.reviewId}`}
              disabled={isBusy || hasHtml}
              onClick={() => onSaveDraft(review.reviewId)}
            >
              Save Draft
            </Button>
            <Button
              size="sm"
              variant="primary"
              leftIcon={<Check className="h-4 w-4" />}
              isLoading={busyKey === `submit-${review.reviewId}`}
              disabled={isBusy || hasHtml}
              onClick={() => onSubmit(review.reviewId)}
            >
              Submit Review
            </Button>
          </div>
        </div>
      </div>
    </Card>
  );
};

const PublishedReviewCard = ({ review, person, skillsMap }) => {
  const skillRatings = Array.isArray(review.skillRatings) ? review.skillRatings : [];

  return (
    <Card className="p-5 sm:p-6">
      <div className="flex flex-col gap-4 sm:flex-row sm:items-start">
        <Avatar
          src={getFullPhotoUrl(person?.profilePhoto)}
          name={person?.name || `User #${review.reviewerId}`}
          size="md"
        />

        <div className="min-w-0 flex-1 space-y-2.5">
          <div className="flex flex-wrap items-start justify-between gap-2">
            <div>
              <h3 className="text-base font-semibold text-slate-900 dark:text-slate-100">
                {person?.name || `User #${review.reviewerId}`}
              </h3>
              <p className="text-xs text-slate-500 dark:text-slate-400">
                Published {formatDateTime(review.publishedAt)}
              </p>
            </div>
            <div className="flex items-center gap-2">
              <StarRatingDisplay value={review.overallRating} />
              <Badge variant="terracotta" size="sm">
                {review.overallRating}.0
              </Badge>
            </div>
          </div>

          {review.feedback && (
            <p className="rounded-xl bg-slate-50 px-4 py-3 text-sm leading-relaxed text-slate-700 dark:bg-slate-800/60 dark:text-slate-300">
              {review.feedback}
            </p>
          )}

          {skillRatings.length > 0 && (
            <div className="flex flex-wrap gap-2 pt-1">
              {skillRatings.map((sr) => (
                <Badge key={sr.skillId} variant="emerald" size="sm">
                  {skillsMap[String(sr.skillId)] || `Skill #${sr.skillId}`}: {sr.rating}/5
                </Badge>
              ))}
            </div>
          )}
        </div>
      </div>
    </Card>
  );
};

const ReviewsPage = () => {
  const { user } = useAuth();
  const { showToast } = useToast();
  const userId = user?.id;

  const [activeTab, setActiveTab] = useState('pending');
  const [pendingReviews, setPendingReviews] = useState([]);
  const [publishedPageData, setPublishedPageData] = useState({
    content: [],
    totalElements: 0,
    totalPages: 0,
    number: 0,
  });
  const [publishedPage, setPublishedPage] = useState(0);
  const [myRating, setMyRating] = useState(null);
  const [people, setPeople] = useState({});
  const [skillsMap, setSkillsMap] = useState({});
  const [drafts, setDrafts] = useState({});
  const [isLoading, setIsLoading] = useState(true);
  const [isRefreshing, setIsRefreshing] = useState(false);
  const [error, setError] = useState('');
  const [busyKey, setBusyKey] = useState('');

  const loadData = useCallback(
    async ({ refresh = false, page = publishedPage } = {}) => {
      if (userId == null) return;
      if (refresh) setIsRefreshing(true);

      try {
        const [pendingRes, publishedRes, ratingRes, skillRows] = await Promise.all([
          getMyPendingReviews(0, 20),
          getPublicUserReviews(userId, page, 10),
          getUserRating(userId),
          getRequestServiceSkills().catch(() => []),
        ]);

        const pendingList = Array.isArray(pendingRes?.content) ? pendingRes.content : [];
        const publishedList = Array.isArray(publishedRes?.content) ? publishedRes.content : [];

        setPendingReviews(pendingList);
        setPublishedPageData({
          content: publishedList,
          totalElements: publishedRes?.totalElements ?? publishedList.length,
          totalPages: publishedRes?.totalPages ?? 0,
          number: publishedRes?.number ?? page,
        });
        setMyRating(ratingRes);
        setSkillsMap(
          Object.fromEntries(
            (Array.isArray(skillRows) ? skillRows : []).map((s) => [String(s.id), s.name])
          )
        );
        setError('');

        // Seed drafts from server data without overwriting unsaved user edits unless absent
        setDrafts((prev) => {
          const next = { ...prev };
          for (const r of pendingList) {
            if (!next[r.reviewId]) {
              const skillMap = {};
              for (const sr of r.skillRatings || []) {
                skillMap[sr.skillId] = sr.rating;
              }
              next[r.reviewId] = {
                overallRating: r.overallRating || 0,
                feedback: r.feedback || '',
                skillRatings: skillMap,
              };
            }
          }
          return next;
        });

        const counterpartIds = [
          ...new Set([
            ...pendingList.map((r) => r.revieweeId),
            ...publishedList.map((r) => r.reviewerId),
          ]),
        ].filter((id) => id != null);

        if (counterpartIds.length > 0) {
          const entries = await Promise.all(
            counterpartIds.map(async (id) => {
              try {
                return [String(id), await getProfileByUserId(id)];
              } catch {
                return [String(id), null];
              }
            })
          );
          setPeople((prev) => ({ ...prev, ...Object.fromEntries(entries) }));
        }
      } catch (err) {
        setError(err.message || 'Could not load reviews. Ensure review-service is running.');
      } finally {
        setIsLoading(false);
        setIsRefreshing(false);
      }
    },
    [userId, publishedPage]
  );

  useEffect(() => {
    const timer = setTimeout(() => {
      loadData({ page: publishedPage });
    }, 0);
    return () => clearTimeout(timer);
  }, [loadData, publishedPage]);

  const handleChangeDraft = (reviewId, patch) => {
    setDrafts((prev) => ({
      ...prev,
      [reviewId]: {
        ...(prev[reviewId] || { overallRating: 0, feedback: '', skillRatings: {} }),
        ...patch,
      },
    }));
  };

  const buildSkillRatingsArray = (skillRatingsMap) =>
    Object.entries(skillRatingsMap || {})
      .filter(([, rating]) => Number(rating) >= 1 && Number(rating) <= 5)
      .map(([skillId, rating]) => ({ skillId: Number(skillId), rating: Number(rating) }));

  const handleSaveDraft = async (reviewId) => {
    const draft = drafts[reviewId] || {};
    if (HTML_TAG_REGEX.test(draft.feedback || '')) {
      showToast({ message: 'Feedback must be plain text without HTML tags.', type: 'error' });
      return;
    }

    setBusyKey(`save-${reviewId}`);
    try {
      const payload = {
        ...(draft.overallRating ? { overallRating: draft.overallRating } : {}),
        feedback: (draft.feedback || '').trim(),
        skillRatings: buildSkillRatingsArray(draft.skillRatings),
      };
      await updateReviewDraft(reviewId, payload);
      showToast({ message: 'Review draft saved.', type: 'success' });
      await loadData({ refresh: true });
    } catch (err) {
      showToast({ message: err.message || 'Could not save draft.', type: 'error', duration: 5000 });
    } finally {
      setBusyKey('');
    }
  };

  const handleSubmitReview = async (reviewId) => {
    const draft = drafts[reviewId] || {};
    if (!draft.overallRating || draft.overallRating < 1 || draft.overallRating > 5) {
      showToast({ message: 'Please select an overall rating from 1 to 5 stars.', type: 'error' });
      return;
    }
    if (HTML_TAG_REGEX.test(draft.feedback || '')) {
      showToast({ message: 'Feedback must be plain text without HTML tags.', type: 'error' });
      return;
    }

    setBusyKey(`submit-${reviewId}`);
    try {
      const payload = {
        overallRating: draft.overallRating,
        feedback: (draft.feedback || '').trim(),
        skillRatings: buildSkillRatingsArray(draft.skillRatings),
      };
      const result = await submitReview(reviewId, payload);
      setDrafts((prev) => {
        const next = { ...prev };
        delete next[reviewId];
        return next;
      });
      const successMsg =
        result?.status === 'PUBLISHED'
          ? 'Both reviews are in — your review is now published!'
          : 'Review submitted! It will publish once your partner submits or at the deadline.';
      showToast({ message: successMsg, type: 'success', duration: 5000 });
      await loadData({ refresh: true });
    } catch (err) {
      showToast({ message: err.message || 'Could not submit review.', type: 'error', duration: 5000 });
    } finally {
      setBusyKey('');
    }
  };

  const formattedAvg =
    myRating?.averageRating != null ? Number(myRating.averageRating).toFixed(1) : '—';

  return (
    <div className="mx-auto max-w-5xl space-y-6 pb-12">
      {/* Header */}
      <div className="flex flex-col gap-4 sm:flex-row sm:items-end sm:justify-between">
        <div>
          <p className="mb-1 text-xs font-bold uppercase tracking-[0.16em] text-terracotta-600 dark:text-terracotta-400">
            Feedback &amp; Trust
          </p>
          <h1 className="text-2xl font-serif font-bold text-slate-900 dark:text-slate-50 sm:text-3xl">
            Reviews &amp; Endorsements
          </h1>
          <p className="mt-1 text-sm text-slate-500 dark:text-slate-400">
            Rate completed skill exchanges and view feedback shared by your peers.
          </p>
        </div>

        <Button
          variant="secondary"
          size="sm"
          leftIcon={<RefreshCw className={`h-4 w-4 ${isRefreshing ? 'animate-spin' : ''}`} />}
          onClick={() => loadData({ refresh: true })}
          disabled={isLoading || isRefreshing}
        >
          Refresh
        </Button>
      </div>

      {/* Rating Overview Cards */}
      <div className="grid gap-4 sm:grid-cols-3">
        <Card glass className="p-5">
          <div className="flex items-center justify-between">
            <div>
              <p className="text-xs font-semibold uppercase tracking-wide text-slate-500 dark:text-slate-400">
                Overall Rating
              </p>
              <div className="mt-2 flex items-baseline gap-2">
                <span className="text-3xl font-serif font-bold text-slate-900 dark:text-slate-50">
                  {formattedAvg}
                </span>
                <span className="text-xs text-slate-400">/ 5.0</span>
              </div>
            </div>
            <div className="flex h-11 w-11 items-center justify-center rounded-2xl bg-amber-500/10 text-amber-500">
              <Star className="h-6 w-6 fill-amber-400 text-amber-400" />
            </div>
          </div>
        </Card>

        <Card glass className="p-5">
          <div className="flex items-center justify-between">
            <div>
              <p className="text-xs font-semibold uppercase tracking-wide text-slate-500 dark:text-slate-400">
                Published Reviews
              </p>
              <p className="mt-2 text-3xl font-serif font-bold text-slate-900 dark:text-slate-50">
                {myRating?.totalReviews ?? 0}
              </p>
            </div>
            <div className="flex h-11 w-11 items-center justify-center rounded-2xl bg-terracotta-500/10 text-terracotta-600 dark:text-terracotta-400">
              <Award className="h-6 w-6" />
            </div>
          </div>
        </Card>

        <Card glass className="p-5">
          <div className="flex items-center justify-between">
            <div>
              <p className="text-xs font-semibold uppercase tracking-wide text-slate-500 dark:text-slate-400">
                Pending to Write
              </p>
              <p className="mt-2 text-3xl font-serif font-bold text-slate-900 dark:text-slate-50">
                {pendingReviews.length}
              </p>
            </div>
            <div className="flex h-11 w-11 items-center justify-center rounded-2xl bg-emerald-500/10 text-emerald-600 dark:text-emerald-400">
              <Sparkles className="h-6 w-6" />
            </div>
          </div>
        </Card>
      </div>

      {/* Tabs */}
      <div className="inline-flex rounded-xl bg-slate-100 p-1 dark:bg-slate-800/80 border border-slate-200/70 dark:border-slate-700/60">
        <button
          type="button"
          onClick={() => setActiveTab('pending')}
          className={`inline-flex items-center gap-2 rounded-lg px-4 py-2 text-sm font-medium transition-all ${
            activeTab === 'pending'
              ? 'bg-white text-terracotta-600 shadow-sm dark:bg-slate-900 dark:text-terracotta-400'
              : 'text-slate-600 hover:text-slate-900 dark:text-slate-400 dark:hover:text-slate-100'
          }`}
        >
          <span>Pending Reviews</span>
          {pendingReviews.length > 0 && (
            <Badge variant="terracotta" size="sm">
              {pendingReviews.length}
            </Badge>
          )}
        </button>

        <button
          type="button"
          onClick={() => setActiveTab('received')}
          className={`inline-flex items-center gap-2 rounded-lg px-4 py-2 text-sm font-medium transition-all ${
            activeTab === 'received'
              ? 'bg-white text-terracotta-600 shadow-sm dark:bg-slate-900 dark:text-terracotta-400'
              : 'text-slate-600 hover:text-slate-900 dark:text-slate-400 dark:hover:text-slate-100'
          }`}
        >
          <span>Reviews Received</span>
          <Badge variant="slate" size="sm">
            {publishedPageData.totalElements}
          </Badge>
        </button>
      </div>

      {error && (
        <Card className="flex flex-col items-start justify-between gap-4 border-rose-500/30 bg-rose-500/5 p-5 sm:flex-row sm:items-center">
          <div>
            <h2 className="font-semibold text-rose-700 dark:text-rose-300">
              Reviews could not be loaded
            </h2>
            <p className="mt-1 text-sm text-slate-600 dark:text-slate-300">{error}</p>
          </div>
          <Button size="sm" variant="outline" onClick={() => loadData({ refresh: true })}>
            Try again
          </Button>
        </Card>
      )}

      {isLoading ? (
        <div className="flex items-center justify-center gap-2 py-16 text-sm text-slate-500">
          <LoaderCircle className="h-5 w-5 animate-spin text-terracotta-500" />
          Loading reviews…
        </div>
      ) : activeTab === 'pending' ? (
        pendingReviews.length === 0 ? (
          <Card className="px-6 py-14 text-center">
            <span className="mx-auto flex h-14 w-14 items-center justify-center rounded-2xl bg-terracotta-500/10 text-terracotta-600 dark:text-terracotta-300">
              <Star className="h-7 w-7" />
            </span>
            <h2 className="mt-4 text-lg font-serif font-semibold text-slate-900 dark:text-slate-100">
              No pending reviews
            </h2>
            <p className="mx-auto mt-2 max-w-md text-sm text-slate-500 dark:text-slate-400">
              Once a video session is marked complete, your review request will appear here for 5 days.
            </p>
          </Card>
        ) : (
          <div className="space-y-4">
            {pendingReviews.map((review) => (
              <PendingReviewCard
                key={review.reviewId}
                review={review}
                person={people[String(review.revieweeId)]}
                skillsMap={skillsMap}
                draft={
                  drafts[review.reviewId] || {
                    overallRating: review.overallRating || 0,
                    feedback: review.feedback || '',
                    skillRatings: {},
                  }
                }
                busyKey={busyKey}
                onChangeDraft={handleChangeDraft}
                onSaveDraft={handleSaveDraft}
                onSubmit={handleSubmitReview}
              />
            ))}
          </div>
        )
      ) : publishedPageData.content.length === 0 ? (
        <Card className="px-6 py-14 text-center">
          <span className="mx-auto flex h-14 w-14 items-center justify-center rounded-2xl bg-amber-500/10 text-amber-500">
            <MessageSquareText className="h-7 w-7" />
          </span>
          <h2 className="mt-4 text-lg font-serif font-semibold text-slate-900 dark:text-slate-100">
            No published reviews yet
          </h2>
          <p className="mx-auto mt-2 max-w-md text-sm text-slate-500 dark:text-slate-400">
            Peer reviews appear here once both participants submit or the 5-day blind window closes.
          </p>
        </Card>
      ) : (
        <div className="space-y-4">
          {publishedPageData.content.map((review) => (
            <PublishedReviewCard
              key={review.reviewId}
              review={review}
              person={people[String(review.reviewerId)]}
              skillsMap={skillsMap}
            />
          ))}

          {publishedPageData.totalPages > 1 && (
            <div className="flex items-center justify-between pt-2">
              <p className="text-xs text-slate-500 dark:text-slate-400">
                Page {publishedPageData.number + 1} of {publishedPageData.totalPages}
              </p>
              <div className="flex gap-2">
                <Button
                  size="sm"
                  variant="secondary"
                  leftIcon={<ChevronLeft className="h-4 w-4" />}
                  disabled={publishedPage === 0}
                  onClick={() => setPublishedPage((p) => Math.max(0, p - 1))}
                >
                  Previous
                </Button>
                <Button
                  size="sm"
                  variant="secondary"
                  rightIcon={<ChevronRight className="h-4 w-4" />}
                  disabled={publishedPage + 1 >= publishedPageData.totalPages}
                  onClick={() => setPublishedPage((p) => p + 1)}
                >
                  Next
                </Button>
              </div>
            </div>
          )}
        </div>
      )}
    </div>
  );
};

export default ReviewsPage;
