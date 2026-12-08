import { useEffect, useRef, useState } from 'react';
import { Link, useNavigate, useParams, useSearchParams } from 'react-router-dom';
import { AlertCircle } from 'lucide-react';
import { bootstrapSession } from '@/lib/auth/bootstrap';
import { loginWithTicket, shouldLaunchCopilot, type TicketLoginError } from '@/lib/auth/ticket-login';
import { readSsoTokenFromSearch, stripSsoTokenFromUrl } from '@/lib/auth/sso-token';
import { launchCopilotMaximized } from '@/lib/copilot-launch';
import { destroyRemoteMicroApps } from '@/lib/nav/destroy-remote-apps';
import { useAuthStore } from '@/stores/auth-store';
import { Alert, AlertDescription } from '@/components/ui/alert';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';

/**
 * OA 整页跳转落地：/sso/:hostId?tokenId= 或 ?BABAIBAN_TOKEN=
 * 与 embed CIP `?ticket=` 不通用。验票成功后写入管理台会话，默认最大化 Copilot。
 */
export function SsoPage() {
  const navigate = useNavigate();
  const { hostId: hostIdParam } = useParams();
  const [searchParams] = useSearchParams();
  const setSession = useAuthStore((s) => s.setSession);
  const [error, setError] = useState('');
  const ranRef = useRef(false);

  useEffect(() => {
    if (ranRef.current) return;
    ranRef.current = true;

    destroyRemoteMicroApps();
    const hostId = (hostIdParam || searchParams.get('hostId') || '').trim();
    const ticket = readSsoTokenFromSearch(searchParams);
    const openCopilot = shouldLaunchCopilot(searchParams.toString());

    if (!hostId || !ticket) {
      setError('缺少登录凭证，请从致远 OA 重新打开');
      return;
    }

    stripSsoTokenFromUrl();

    void (async () => {
      try {
        const data = await loginWithTicket({ hostId, ticket });
        // OA SSO 不强制改密（与账号密码登录、embed CIP 策略一致：仅账密登录仍可强制）
        setSession({
          ...data,
          user: { ...data.user, mustChangePassword: false },
        });
        await bootstrapSession();
        if (openCopilot) {
          launchCopilotMaximized();
        }
        navigate('/portal', { replace: true });
      } catch (err) {
        const e = err as TicketLoginError;
        setError(
          typeof e?.message === 'string' && e.message
            ? e.message
            : 'ticket 登录失败，请从致远 OA 重新打开',
        );
      }
    })();
  }, [hostIdParam, navigate, searchParams, setSession]);

  return (
    <div className="flex min-h-screen items-center justify-center bg-background p-6">
      <Card className="w-full max-w-sm border shadow-card">
        <CardHeader className="space-y-1">
          <CardTitle className="text-xl">致远单点登录</CardTitle>
          <CardDescription>
            {error ? '未能完成认证' : '正在验证身份并打开 AI Copilot…'}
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

export default SsoPage;
