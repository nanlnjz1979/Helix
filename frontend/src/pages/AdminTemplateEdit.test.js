import React from 'react';
import '@testing-library/jest-dom';
import { render, screen } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import AdminTemplateEdit from './AdminTemplateEdit';

test.each([
  '/admin/templates/create',
  '/admin/templates/template-1/edit'
])('redirects legacy template editor route %s to the template management page', (path) => {
  render(
    <MemoryRouter initialEntries={[path]}>
      <Routes>
        <Route path="/admin/templates/create" element={<AdminTemplateEdit />} />
        <Route path="/admin/templates/:templateId/edit" element={<AdminTemplateEdit />} />
        <Route path="/admin/templates" element={<div>模板管理目标页</div>} />
      </Routes>
    </MemoryRouter>
  );

  expect(screen.getByText('模板管理目标页')).toBeInTheDocument();
});
