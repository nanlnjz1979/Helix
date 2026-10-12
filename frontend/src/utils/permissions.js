/**
 * 从登录身份（localStorage.user）里读权限集合。
 *
 * 解析失败按「无权限」处理：宁可不显示按钮，也不要因为脏数据把入口露出来。
 * 这只是显示层的门控，真正的越权防护在服务端。
 */
export function readPermissions() {
  try {
    const user = JSON.parse(window.localStorage.getItem('user') || 'null');
    return new Set(Array.isArray(user?.permissions) ? user.permissions : []);
  } catch {
    return new Set();
  }
}
