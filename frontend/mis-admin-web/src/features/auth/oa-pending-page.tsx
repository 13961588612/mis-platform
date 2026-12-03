import { useEffect, useRef, useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { AlertCircle } from 'lucide-react';
import { bootstrapSession } from '@/lib/auth/bootstrap';
import { loginOaPending, type OaPendingLoginError } from '@/lib/auth/oa-pending-login';
import { destroyRemoteMicroApps } from '@/lib/nav/destroy-remote-apps';
import { useAuthStore } from '@/stores/auth-store';
import { Alert, AlertDescription } from '@/components/ui/alert';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';

/**
 * CIP 待办打开页：/oa/pending?taskId=&v5ticket=
 * Guest/Protected 外；验票后进裸审批页。
 */
export function OaPendingPage() {
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();
  const setSession = useAuthStore((s) => s.setSession);
  const [error, setError] = useState('');
  const ranRef = useRef(false);

  useEffect(() => {
    if (ranRef.current) return;
    ranRef.current = true;

    destroyRemoteMicroApps();
    const taskId = (searchParams.get('taskId') || '').trim();
    const ticket = (searchParams.get('v5ticket') || searchParams.get('ticket') || '').trim();
    const hostId = (searchParams.get('hostId') || 'seeyon-a8').trim();

    if (!taskId || !ticket) {
      setError('缺少待办凭证，请从致远 OA 重新打开');
      return;
    }

    void (async () => {
      try {
        const data = await loginOaPending({ taskId, ticket, hostId });
        setSession(data);
        await bootstrapSession();
        if (data.user.mustChangePassword) {
          navigate('/change-password', { replace: true });
          return;
        }
        navigate(`/task/process-view/${data.instanceId}`, { replace: true });
      } catch (err) {
        const e = err as OaPendingLoginError;
        setError(
          typeof e?.message === 'string' && e.message
            ? e.message
            : '待办登录失败，请从致远 OA 重新打开',
        );
      }
    })();
  }, [navigate, searchParams, setSession]);

  return (
    <div className="flex min-h-screen items-center justify-center bg-background p-6" data-testid="oa-pending-page">
      <Card className="w-full max-w-sm border shadow-card">
        <CardHeader className="space-y-1">
          <CardTitle className="text-xl">打开审批待办</CardTitle>
          <CardDescription>
            {error ? '未能完成认证' : '正在验证身份并打开审批页…'}
          </CardDescription>
        </CardHeader>
        <CardContent className="space-y-4">
          {error ? (
            <Alert variant="destructive">
              <AlertDescription className="flex items-start gap-2">
                <AlertCircle className="mt-0.5 h-4 w-4 shrink-0" />
                <span>{error}</span>
              </AlertDescription>
            </Alert>
          ) : (
            <p className="text-sm text-muted-foreground">请稍候，不要关闭此页。</p>
          )}
          {error ? (
            <Link to="/login" className="text-sm text-primary underline-offset-4 hover:underline">
              改用账号密码登录
            </Link>
          ) : null}
        </CardContent>
      </Card>
    </div>
  );
}

export default OaPendingPage;
