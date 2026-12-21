import { JsonPipe } from '@angular/common';
import { Component, computed, DestroyRef, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NgbActiveModal } from '@ng-bootstrap/ng-bootstrap/modal';
import { Marked } from 'marked';
import { finalize } from 'rxjs';

import { ICompetitor } from '../competitor.model';
import { IPerplexityResponse } from '../perplexity-response.model';
import { CompetitorService } from '../service/competitor.service';

const markdownParser = new Marked({
  renderer: {
    html: () => '',
    image: () => '',
  },
});

@Component({
  templateUrl: './competitor-perplexity-dialog.html',
  imports: [JsonPipe],
})
export class CompetitorPerplexityDialog {
  competitor!: ICompetitor;
  canEdit = false;

  readonly details = signal<IPerplexityResponse | null>(null);
  readonly loading = signal(false);
  readonly error = signal<string | null>(null);
  readonly mode = signal<'markdown' | 'json'>('markdown');

  readonly markdownHtml = computed(() =>
    markdownParser.parse(this.details()?.markdown ?? '', {
      async: false,
    }),
  );

  private readonly competitorService = inject(CompetitorService);
  private readonly activeModal = inject(NgbActiveModal);
  private readonly destroyRef = inject(DestroyRef);

  load(refresh = false): void {
    if (this.loading() || (refresh && !this.canEdit)) {
      return;
    }

    this.loading.set(true);
    this.error.set(null);

    const request$ = refresh
      ? this.competitorService.refreshPerplexityDetails(this.competitor.id)
      : this.competitorService.getPerplexityDetails(this.competitor.id);

    request$
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.loading.set(false)),
      )
      .subscribe({
        next: result => this.details.set(result),
        error: (error: HttpErrorResponse) => {
          this.error.set(
            error.status === 403 ? 'Недостаточно прав для обновления информации.' : 'Не удалось получить информацию о конкуренте.',
          );
        },
      });
  }

  close(): void {
    this.activeModal.close();
  }
}
