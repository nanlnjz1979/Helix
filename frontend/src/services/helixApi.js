import axios from 'axios';

const baseURL = process.env.REACT_APP_API_BASE_URL || process.env.VITE_API_BASE_URL || '/api/v1';
const healthBaseURL = process.env.REACT_APP_HEALTH_BASE_URL || process.env.VITE_HEALTH_BASE_URL || '';

function createClient(clientBaseURL) {
  const client = axios.create({
    baseURL: clientBaseURL,
    timeout: 5000,
    headers: { 'Content-Type': 'application/json' }
  });

  client.interceptors.request.use((config) => {
    const token = window.localStorage.getItem('token');
    if (token) {
      config.headers = config.headers || {};
      config.headers.Authorization = `Bearer ${token}`;
    }
    return config;
  });

  return client;
}

export const helixApi = createClient(baseURL);
export const healthHttpClient = createClient(healthBaseURL);

export const healthClient = {
  async getLive() {
    const response = await healthHttpClient.get('/health/live');
    return response.data;
  },
  async getReady() {
    const response = await healthHttpClient.get('/health/ready');
    return response.data;
  }
};
