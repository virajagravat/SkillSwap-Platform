const GATEWAY_URL = 'http://localhost:8086';
const DIRECT_URL = 'http://localhost:8092';
const STORAGE_KEY_TOKEN = 'skillswap_token';

const authHeaders = () => {
  const token = localStorage.getItem(STORAGE_KEY_TOKEN);
  return token ? { Authorization: `Bearer ${token}` } : {};
};

const handleResponse = async (response) => {
  if (!response.ok) {
    const text = await response.text();
    let message = `HTTP Error ${response.status}`;
    try {
      const body = JSON.parse(text);
      message = body.detail || body.message || body.error || message;
    } catch {
      if (text) message = text;
    }
    const error = new Error(message);
    error.status = response.status;
    throw error;
  }
  const text = await response.text();
  return text.trim() ? JSON.parse(text) : null;
};

const sendRequest = async (baseUrl, path, method = 'GET', body) => {
  const response = await fetch(`${baseUrl}${path}`, {
    method,
    headers: {
      ...authHeaders(),
      ...(body !== undefined ? { 'Content-Type': 'application/json' } : {}),
    },
    ...(body !== undefined ? { body: JSON.stringify(body) } : {}),
  });
  return handleResponse(response);
};

const withFallback = async (path, method = 'GET', body) => {
  try {
    return await sendRequest(GATEWAY_URL, path, method, body);
  } catch (error) {
    // Only fall back to direct service port when Gateway itself is unreachable or returns 5xx.
    if (error.status && error.status < 500) {
      throw error;
    }
    return sendRequest(DIRECT_URL, path, method, body);
  }
};

export const getMyPendingReviews = (page = 0, size = 20) =>
  withFallback(`/api/reviews/me/pending?page=${encodeURIComponent(page)}&size=${encodeURIComponent(size)}`);

export const getReviewDetails = (reviewId) =>
  withFallback(`/api/reviews/${encodeURIComponent(reviewId)}`);

export const updateReviewDraft = (reviewId, payload) =>
  withFallback(`/api/reviews/${encodeURIComponent(reviewId)}`, 'PATCH', payload);

export const submitReview = (reviewId, payload) =>
  withFallback(`/api/reviews/${encodeURIComponent(reviewId)}/submit`, 'POST', payload);

export const getPublicUserReviews = (userId, page = 0, size = 10) =>
  withFallback(`/api/users/${encodeURIComponent(userId)}/reviews?page=${encodeURIComponent(page)}&size=${encodeURIComponent(size)}`);

export const getUserRating = (userId) =>
  withFallback(`/api/users/${encodeURIComponent(userId)}/rating`);

export const getSkillRating = (skillId) =>
  withFallback(`/api/skills/${encodeURIComponent(skillId)}/rating`);

export const hideReview = (reviewId, reason) =>
  withFallback(`/api/admin/reviews/${encodeURIComponent(reviewId)}/hide`, 'POST', { reason });

export const restoreReview = (reviewId, reason) =>
  withFallback(`/api/admin/reviews/${encodeURIComponent(reviewId)}/restore`, 'POST', { reason });

export const removeReview = (reviewId, reason) =>
  withFallback(`/api/admin/reviews/${encodeURIComponent(reviewId)}/remove`, 'POST', { reason });
