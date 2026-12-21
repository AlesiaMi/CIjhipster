import { DatePipe, JsonPipe } from '@angular/common';
import { Component, computed, DestroyRef, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NgbActiveModal } from '@ng-bootstrap/ng-bootstrap/modal';
import { Marked } from 'marked';
import { finalize, Observable } from 'rxjs';

import { ICompetitor } from '../competitor.model';
import { DraftMode, IPerplexityDraft, IPerplexityResponse } from '../perplexity-response.model';
import { CompetitorService } from '../service/competitor.service';

const markdownParser = new Marked({
  renderer: {
    html: () => '',
    image: () => '',
  },
});

@Component({
  templateUrl: './competitor-perplexity-dialog.html',
  imports: [JsonPipe, DatePipe],
})
export class CompetitorPerplexityDialog {
  competitor!: ICompetitor;
  canEdit = false;

  readonly saved = signal<IPerplexityResponse | null>(null);
  readonly draft = signal<IPerplexityDraft | null>(null);
  readonly details = computed(() => this.draft()?.report ?? this.saved());
  readonly loading = signal(false);
  readonly loaded = signal(false);
  readonly live = signal(false);
  readonly error = signal<string | null>(null);
  readonly notice = signal<string | null>(null);
  readonly question = signal('');
  readonly mode = signal<'markdown' | 'json'>('markdown');
  readonly markdownHtml = computed(() => markdownParser.parse(this.details()?.markdown ?? '', { async: false }));
  readonly blocked = computed(() => this.draft()?.report.mock === true && this.saved()?.mock === false);

  private readonly api = inject(CompetitorService);
  private readonly activeModal = inject(NgbActiveModal);
  private readonly destroyRef = inject(DestroyRef);

  load(): void {
    this.run(this.api.getPerplexityDetails(this.competitor.id), response => {
      this.saved.set(response.body);
      this.live.set(response.headers.get('X-Perplexity-Live') === 'true');
      this.loaded.set(true);
    });
  }

  start(mode: DraftMode): void {
    if (!this.canEdit || this.loading() || this.draft() || !this.loaded()) return;
    if (mode === 'LIVE' && (!this.live() || !window.confirm('Выполнить новый поиск? Будут списаны API-кредиты Perplexity.'))) return;
    this.run(this.api.createDraft(this.competitor.id, mode), result => this.draft.set(result));
  }

  send(): void {
    const draft = this.draft();
    const question = this.question().trim();
    if (!this.canEdit || this.loading() || !draft || !question || question.length > 2000 || draft.messages.length >= 12) return;
    const paid = !draft.report.mock;
    if (paid && (!this.live() || !window.confirm('Отправить уточнение по отчёту без нового поиска? Ответ расходует API-кредиты.'))) return;
    this.run(this.api.sendQuestion(this.competitor.id, draft.draftId, question, paid), result => {
      this.draft.set(result);
      this.question.set('');
    });
  }

  save(): void {
    const draft = this.draft();
    if (!this.canEdit || !draft || this.loading() || this.blocked()) return;
    this.run(this.api.saveDraft(this.competitor.id, draft.draftId), report => {
      this.saved.set(report);
      this.resetDraft();
      this.notice.set('Анализ сохранён в карточке. Переписка удалена.');
    });
  }

  cancel(close = false): void {
    const draft = this.draft();
    if (!draft || this.loading()) return;
    this.run(this.api.cancelDraft(this.competitor.id, draft.draftId), () => {
      this.resetDraft();
      if (close) this.activeModal.close();
      else this.notice.set('Черновик удалён. Сохранённый анализ не изменился.');
    });
  }

  close(): void {
    if (this.loading()) return;
    if (!this.draft()) this.activeModal.close();
    else if (this.error() && window.confirm('Закрыть без сохранения? Если черновик остался в Redis, он удалится через 30 минут.')) {
      this.activeModal.close();
    } else if (!this.error() && window.confirm('Закрыть и удалить несохранённый черновик?')) this.cancel(true);
  }

  private resetDraft(): void {
    this.draft.set(null);
    this.question.set('');
  }

  private run<T>(request: Observable<T>, onSuccess: (value: T) => void): void {
    if (this.loading()) return;
    this.loading.set(true);
    this.error.set(null);
    this.notice.set(null);
    request
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.loading.set(false)),
      )
      .subscribe({
        next: onSuccess,
        error: (e: HttpErrorResponse) => {
          if (e.status === 404 && this.draft()) {
            this.resetDraft();
            this.error.set('Черновик недоступен или истёк. Откройте карточку заново.');
          } else {
            const errors: Record<number, string> = {
              400: 'Проверьте длину вопроса и количество уточнений.',
              403: 'Проверьте права на изменение и разрешение реальных запросов.',
              404: 'Карточка или анализ недоступны. Откройте список заново.',
              409: 'Карточка изменилась или черновик занят. Проверьте сохранённый анализ перед продолжением.',
              502: 'Ответ Perplexity не удалось подтвердить. Черновик не обновлён.',
              504: 'Ответ задерживается. Перед повтором проверьте расход кредитов.',
            };
            this.error.set(errors[e.status] ?? 'Не удалось подтвердить результат операции. Проверьте карточку перед повтором.');
          }
        },
      });
  }
}
