import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { ApplicationSettings } from './application-settings.model';

@Injectable({
  providedIn: 'root',
})
export class ApplicationSettingsService {
  private readonly http = inject(HttpClient);

  private readonly resourceUrl = '/api/admin/application-settings';

  // Получение текущих настроек
  getSettings(): Observable<ApplicationSettings> {
    return this.http.get<ApplicationSettings>(this.resourceUrl);
  }

  // Сохранение изменённых настроек
  updateSettings(settings: ApplicationSettings): Observable<ApplicationSettings> {
    return this.http.put<ApplicationSettings>(this.resourceUrl, settings);
  }
}
