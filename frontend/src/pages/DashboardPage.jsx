import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { Sparkles, Zap, Calendar, Inbox, Star, Clock, ArrowRight } from 'lucide-react';
import Card from '../components/ui/Card';
import Badge from '../components/ui/Badge';
import Button from '../components/ui/Button';
import { useAuth } from '../contexts/AuthContext';
import { getMyPendingReviews, getUserRating } from '../services/reviewApi';

const DashboardPage = () => {
  const { user } = useAuth();
  const [ratingSummary, setRatingSummary] = useState(null);
  const [pendingReviews, setPendingReviews] = useState([]);
  const [pendingTotal, setPendingTotal] = useState(0);

  useEffect(() => {
    const userId = user?.id;
    if (!userId) return;
    let cancelled = false;
    Promise.allSettled([
      getUserRating(userId),
      getMyPendingReviews(0, 3),
    ]).then(([ratingResult, pendingResult]) => {
      if (cancelled) return;
      setRatingSummary(ratingResult.status === 'fulfilled' ? ratingResult.value : null);
      if (pendingResult.status === 'fulfilled') {
        const items = Array.isArray(pendingResult.value?.content)
          ? pendingResult.value.content
          : Array.isArray(pendingResult.value)
            ? pendingResult.value
            : [];
        setPendingReviews(items);
        setPendingTotal(pendingResult.value?.totalElements ?? items.length);
      } else {
        setPendingReviews([]);
        setPendingTotal(0);
      }
    });
    return () => {
      cancelled = true;
    };
  }, [user?.id]);

  return (
    <div className="space-y-6">
      <div className="flex flex-col sm:flex-row items-start sm:items-center justify-between gap-4">
        <div>
          <h1 className="text-2xl sm:text-3xl font-serif font-bold text-slate-900 dark:text-slate-50">
            Welcome back, {user?.fullName || 'Developer'}! 👋
          </h1>
          <p className="text-xs sm:text-sm text-slate-500 dark:text-slate-400 mt-1">
            Here is your SkillSwap activity overview and active skill exchanges.
          </p>
        </div>
        <Badge variant="terracotta" size="lg" dot>
          Active Member
        </Badge>
      </div>

      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
        <Card glass className="p-4 flex items-center gap-4">
          <div className="w-10 h-10 rounded-xl bg-terracotta-500/10 text-terracotta-500 flex items-center justify-center shrink-0">
            <Zap className="w-5 h-5" />
          </div>
          <div>
            <p className="text-[11px] text-slate-400 uppercase font-bold">Skills Swapping</p>
            <p className="text-lg font-bold text-slate-900 dark:text-slate-100">
              {(user?.skillsToTeach?.length || 0) + (user?.skillsToLearn?.length || 0)} Active
            </p>
          </div>
        </Card>

        <Card glass className="p-4 flex items-center gap-4">
          <div className="w-10 h-10 rounded-xl bg-emerald-500/10 text-emerald-500 flex items-center justify-center shrink-0">
            <Calendar className="w-5 h-5" />
          </div>
          <div>
            <p className="text-[11px] text-slate-400 uppercase font-bold">Completed Swaps</p>
            <p className="text-lg font-bold text-slate-900 dark:text-slate-100">
              {user?.swapsCompleted || 0} Sessions
            </p>
          </div>
        </Card>

        <Card glass className="p-4 flex items-center gap-4">
          <div className="w-10 h-10 rounded-xl bg-amber-500/10 text-amber-500 flex items-center justify-center shrink-0">
            <Sparkles className="w-5 h-5" />
          </div>
          <div>
            <p className="text-[11px] text-slate-400 uppercase font-bold">Rating Score</p>
            <p className="text-lg font-bold text-slate-900 dark:text-slate-100">
              {ratingSummary && ratingSummary.totalReviews > 0
                ? `${Number(ratingSummary.averageRating).toFixed(1)} ★ (${ratingSummary.totalReviews})`
                : 'No reviews yet'}
            </p>
          </div>
        </Card>

        <Card glass className="p-4 flex items-center gap-4">
          <div className="w-10 h-10 rounded-xl bg-sky-500/10 text-sky-500 flex items-center justify-center shrink-0">
            <Inbox className="w-5 h-5" />
          </div>
          <div>
            <p className="text-[11px] text-slate-400 uppercase font-bold">Pending Reviews</p>
            <p className="text-lg font-bold text-slate-900 dark:text-slate-100">
              {pendingTotal} Due
            </p>
          </div>
        </Card>
      </div>

      {/* Review Reminder Card */}
      <Card glass className="p-5 sm:p-6">
        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
          <div className="space-y-1">
            <div className="flex items-center gap-2">
              <Star className="w-5 h-5 text-terracotta-500" />
              <h2 className="text-lg font-serif font-bold text-slate-900 dark:text-slate-100">
                Session Reviews & Feedback
              </h2>
              {pendingTotal > 0 && (
                <Badge variant="terracotta" size="sm" dot>
                  {pendingTotal} pending
                </Badge>
              )}
            </div>
            <p className="text-xs sm:text-sm text-slate-500 dark:text-slate-400">
              {pendingTotal > 0
                ? 'You have completed skill swaps waiting for your blind review within the 5-day window.'
                : 'All caught up! Complete a skill session to exchange blind feedback with your peer.'}
            </p>
          </div>

          <div className="flex flex-wrap gap-2 shrink-0">
            <Link to="/sessions">
              <Button variant="outline" size="sm">
                View Sessions
              </Button>
            </Link>
            <Link to="/reviews">
              <Button
                variant="primary"
                size="sm"
                rightIcon={<ArrowRight className="w-4 h-4" />}
              >
                {pendingTotal > 0 ? 'Write Reviews' : 'Open Reviews Hub'}
              </Button>
            </Link>
          </div>
        </div>

        {pendingReviews.length > 0 && (
          <div className="mt-4 pt-4 border-t border-slate-200/70 dark:border-slate-800 grid grid-cols-1 md:grid-cols-3 gap-3">
            {pendingReviews.map((review) => (
              <Link
                key={review.reviewId}
                to="/reviews"
                className="p-3 rounded-xl bg-slate-50/80 dark:bg-slate-800/50 border border-slate-200/70 dark:border-slate-800 hover:border-terracotta-400/60 transition-colors space-y-1.5"
              >
                <div className="flex items-center justify-between gap-2">
                  <span className="text-xs font-semibold text-slate-800 dark:text-slate-100">
                    Review for Member #{review.revieweeId}
                  </span>
                  <Badge variant="amber" size="sm">
                    {review.status}
                  </Badge>
                </div>
                <p className="text-[11px] text-slate-500 dark:text-slate-400 flex items-center gap-1">
                  <Clock className="w-3.5 h-3.5 text-terracotta-500" />
                  {review.deadlineAt
                    ? `Due ${new Date(review.deadlineAt).toLocaleDateString()}`
                    : '5-day review window'}
                </p>
              </Link>
            ))}
          </div>
        )}
      </Card>
    </div>
  );
};

export default DashboardPage;
